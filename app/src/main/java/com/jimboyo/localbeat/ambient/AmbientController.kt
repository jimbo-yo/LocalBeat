package com.jimboyo.localbeat.ambient

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.net.Uri
import android.os.Process
import android.provider.OpenableColumns
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.Locale
import kotlin.math.max

/**
 * App-wide controller for continuous pure-Rust background music (`localbeat-ambient`).
 *
 * Manages native session lifetime, SoundFont import/removal/auto-detection,
 * preference persistence, Android AudioFocus, and the dedicated `AudioTrack` thread.
 */
class AmbientController(private val appContext: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val audioManager = appContext.getSystemService(AudioManager::class.java)
    private val soundFontsDir = File(appContext.filesDir, "soundfonts")

    private val handleLock = Any()
    @Volatile
    private var nativeHandle: Long = 0L
    @Volatile
    private var initialized = false
    @Volatile
    private var ducked = false
    @Volatile
    private var pausedByFocusLoss = false

    @Volatile
    var onWillPlay: (() -> Unit)? = null

    private val _state = MutableStateFlow(AmbientState(available = AmbientNative.isLoaded))
    val state: StateFlow<AmbientState> = _state.asStateFlow()

    @Volatile
    private var playbackThread: Thread? = null
    @Volatile
    private var shouldRender = false
    private var noisyReceiverRegistered = false

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                pause()
            }
        }
    }

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                pausedByFocusLoss = false
                pause()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                if (_state.value.playing) {
                    pausedByFocusLoss = true
                    pauseInternal(keepFocusRequest = true)
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                ducked = true
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                ducked = false
                if (pausedByFocusLoss) {
                    pausedByFocusLoss = false
                    play()
                }
            }
        }
    }

    private val focusRequest: AudioFocusRequest by lazy {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setOnAudioFocusChangeListener(focusListener)
            .build()
    }

    init {
        loadSavedSettingsIntoState()
        if (AmbientNative.isLoaded) {
            scope.launch { ensureInitialized() }
        }
    }

    private fun loadSavedSettingsIntoState() {
        val genre = AmbientGenre.fromId(prefs.getInt(KEY_GENRE, AmbientGenre.CLASSICAL.id))
        val intensity = prefs.getFloat(KEY_INTENSITY, 0.40f).coerceIn(0f, 1f)
        val defaultSf = prefs.getString(KEY_DEFAULT_SF, null)?.takeIf { it.isNotBlank() }
        val routes = decodeRoutes(prefs.getString(KEY_ROUTES, null))
        val presets = decodePresets(prefs.getString(KEY_PRESETS, null))
        _state.update {
            it.copy(
                genre = genre,
                intensity = intensity,
                defaultSoundFont = defaultSf,
                routes = routes,
                presets = presets,
                status = it.status.copy(genre = genre, intensity = intensity),
            )
        }
    }

    fun ensureInitialized() {
        if (!AmbientNative.isLoaded) return
        val handle = ensureHandle()
        if (handle == 0L) return

        synchronized(handleLock) {
            if (initialized) return
            initialized = true

            val discovered = scanSoundFontsLocked()
            val savedDefault = _state.value.defaultSoundFont
            var activeDefault: String? = null
            var loadErr: String? = null

            if (savedDefault != null) {
                val target = discovered.firstOrNull { it.fileName == savedDefault }
                if (target != null) {
                    val res = parseKeyResultJson(AmbientNative.nativeLoadSoundFont(handle, target.file.absolutePath))
                    res.onSuccess { activeDefault = target.fileName }
                        .onFailure { loadErr = "SoundFont couldn't be loaded: ${it.message}" }
                }
            } else {
                val first = discovered.firstOrNull { it.catalog?.isGm == true } ?: discovered.firstOrNull()
                if (first != null && parseKeyResultJson(AmbientNative.nativeLoadSoundFont(handle, first.file.absolutePath)).isSuccess) {
                    activeDefault = first.fileName
                }
            }

            // Preload a GM fallback if the active default isn't a full GM bank.
            val activeIsGm = discovered.firstOrNull { it.fileName == activeDefault }?.catalog?.isGm == true
            if (!activeIsGm) {
                discovered.firstOrNull { it.catalog?.isGm == true }?.let { gm ->
                    AmbientNative.nativePreloadSoundFont(handle, gm.file.absolutePath)
                }
            }

            // Restore per-instrument SoundFont routes and preset overrides.
            val currentRoutes = _state.value.routes.toMutableMap()
            for ((instKey, route) in _state.value.routes) {
                val inst = AmbientInstrument.fromKey(instKey) ?: continue
                when (route) {
                    AmbientRoute.Default -> Unit
                    AmbientRoute.Builtin -> AmbientNative.nativeSetInstrumentRoute(handle, inst.key, 1, "")
                    is AmbientRoute.SoundFont -> {
                        val file = discovered.firstOrNull { it.fileName == route.fileName }?.file
                        if (file != null && parseKeyResultJson(AmbientNative.nativePreloadSoundFont(handle, file.absolutePath)).isSuccess) {
                            AmbientNative.nativeSetInstrumentRoute(handle, inst.key, 2, route.fileName)
                        } else {
                            currentRoutes.remove(instKey)
                        }
                    }
                }
            }

            for ((instKey, pair) in _state.value.presets) {
                if (AmbientInstrument.fromKey(instKey) != null) {
                    AmbientNative.nativeSetInstrumentPreset(handle, instKey, pair.first, pair.second)
                }
            }

            val status = parseStatusJson(AmbientNative.nativeStatusJson(handle), _state.value.genre, _state.value.intensity)
            _state.update {
                it.copy(
                    soundFonts = discovered,
                    defaultSoundFont = activeDefault,
                    routes = currentRoutes,
                    status = status,
                    error = loadErr,
                )
            }
        }
    }

    private fun ensureHandle(): Long {
        if (!AmbientNative.isLoaded) return 0L
        synchronized(handleLock) {
            if (nativeHandle == 0L) {
                val s = _state.value
                nativeHandle = AmbientNative.nativeCreate(s.genre.id, s.intensity)
            }
            return nativeHandle
        }
    }

    private fun scanSoundFontsLocked(): List<SoundFontInfo> {
        val dir = soundFontsDir
        if (!dir.exists()) return emptyList()
        val files = dir.listFiles { f -> f.isFile && f.extension.equals("sf2", ignoreCase = true) }
            ?.sortedBy { it.name.lowercase(Locale.ROOT) }
            .orEmpty()
        return files.map { file ->
            val cat = parseInspectJson(AmbientNative.nativeInspectSoundFontJson(file.absolutePath)).getOrNull()
            SoundFontInfo(
                file = file,
                fileName = file.name,
                displayName = file.nameWithoutExtension,
                sizeBytes = file.length(),
                catalog = cat,
            )
        }
    }

    fun setGenre(genre: AmbientGenre) {
        _state.update { it.copy(genre = genre, status = it.status.copy(genre = genre)) }
        prefs.edit().putInt(KEY_GENRE, genre.id).apply()
        val h = nativeHandle
        if (h != 0L) {
            AmbientNative.nativeSetGenre(h, genre.id)
            refreshStatus(h)
        }
    }

    fun setIntensity(intensity: Float) {
        val clamped = intensity.coerceIn(0f, 1f)
        _state.update { it.copy(intensity = clamped, status = it.status.copy(intensity = clamped)) }
        prefs.edit().putFloat(KEY_INTENSITY, clamped).apply()
        val h = nativeHandle
        if (h != 0L) {
            AmbientNative.nativeSetIntensity(h, clamped)
        }
    }

    fun nextVariation() {
        val h = nativeHandle
        if (h != 0L) {
            AmbientNative.nativeNextVariation(h)
            refreshStatus(h)
        }
    }

    fun selectDefaultSoundFont(fileName: String?) {
        if (!AmbientNative.isLoaded) return
        scope.launch {
            ensureInitialized()
            val h = ensureHandle()
            if (h == 0L) return@launch

            val routesNow = _state.value.routes
            val clearedPresets = clearDefaultRoutedPresets(h, routesNow)

            if (fileName == null) {
                AmbientNative.nativeSetDefaultSoundFont(h, "")
                prefs.edit().remove(KEY_DEFAULT_SF).apply()
                _state.update {
                    it.copy(
                        defaultSoundFont = null,
                        presets = clearedPresets,
                        error = null,
                        status = parseStatusJson(AmbientNative.nativeStatusJson(h), it.genre, it.intensity),
                    )
                }
                return@launch
            }

            val info = _state.value.soundFonts.firstOrNull { it.fileName == fileName }
            if (info == null) {
                _state.update { it.copy(error = "SoundFont file not found") }
                return@launch
            }
            val res = parseKeyResultJson(AmbientNative.nativeLoadSoundFont(h, info.file.absolutePath))
            res.onSuccess {
                // Ensure a GM fallback stays preloaded when switching to a solo/specialty pack.
                if (info.catalog?.isGm != true) {
                    _state.value.soundFonts.firstOrNull { it.catalog?.isGm == true }?.let { gm ->
                        AmbientNative.nativePreloadSoundFont(h, gm.file.absolutePath)
                    }
                }
                prefs.edit().putString(KEY_DEFAULT_SF, info.fileName).apply()
                _state.update {
                    it.copy(
                        defaultSoundFont = info.fileName,
                        presets = clearedPresets,
                        error = null,
                        status = parseStatusJson(AmbientNative.nativeStatusJson(h), it.genre, it.intensity),
                    )
                }
            }.onFailure { err ->
                _state.update { it.copy(error = "Couldn't load SoundFont: ${err.message}") }
            }
        }
    }

    fun setInstrumentRoute(inst: AmbientInstrument, route: AmbientRoute) {
        if (!AmbientNative.isLoaded) return
        scope.launch {
            ensureInitialized()
            val h = ensureHandle()
            if (h == 0L) return@launch

            val prev = _state.value.routes[inst.key] ?: AmbientRoute.Default
            when (route) {
                AmbientRoute.Default -> AmbientNative.nativeSetInstrumentRoute(h, inst.key, 0, "")
                AmbientRoute.Builtin -> AmbientNative.nativeSetInstrumentRoute(h, inst.key, 1, "")
                is AmbientRoute.SoundFont -> {
                    val info = _state.value.soundFonts.firstOrNull { it.fileName == route.fileName }
                    if (info == null) {
                        _state.update { it.copy(error = "SoundFont not found: ${route.fileName}") }
                        return@launch
                    }
                    val preload = parseKeyResultJson(AmbientNative.nativePreloadSoundFont(h, info.file.absolutePath))
                    if (preload.isFailure) {
                        _state.update { it.copy(error = "Couldn't load SoundFont: ${preload.exceptionOrNull()?.message}") }
                        return@launch
                    }
                    AmbientNative.nativeSetInstrumentRoute(h, inst.key, 2, route.fileName)
                }
            }

            val newRoutes = _state.value.routes.toMutableMap().apply {
                if (route == AmbientRoute.Default) remove(inst.key) else put(inst.key, route)
            }
            val newPresets = _state.value.presets.toMutableMap()
            if (route != prev) {
                AmbientNative.nativeSetInstrumentPreset(h, inst.key, -1, 0)
                newPresets.remove(inst.key)
            }
            saveMixPrefs(newRoutes, newPresets)
            _state.update {
                it.copy(
                    routes = newRoutes,
                    presets = newPresets,
                    error = null,
                    status = parseStatusJson(AmbientNative.nativeStatusJson(h), it.genre, it.intensity),
                )
            }
        }
    }

    fun setInstrumentPreset(inst: AmbientInstrument, preset: Pair<Int, Int>?) {
        if (!AmbientNative.isLoaded) return
        val h = ensureHandle()
        if (h == 0L) return

        if (preset == null) {
            AmbientNative.nativeSetInstrumentPreset(h, inst.key, -1, 0)
        } else {
            AmbientNative.nativeSetInstrumentPreset(h, inst.key, preset.first, preset.second)
        }
        val newPresets = _state.value.presets.toMutableMap().apply {
            if (preset == null) remove(inst.key) else put(inst.key, preset)
        }
        prefs.edit().putString(KEY_PRESETS, encodePresets(newPresets)).apply()
        _state.update { it.copy(presets = newPresets) }
    }

    fun resetMix(genre: AmbientGenre) {
        if (!AmbientNative.isLoaded) return
        val h = ensureHandle()
        val newRoutes = _state.value.routes.toMutableMap()
        val newPresets = _state.value.presets.toMutableMap()
        for (inst in genre.instruments) {
            if (h != 0L) {
                AmbientNative.nativeSetInstrumentRoute(h, inst.key, 0, "")
                AmbientNative.nativeSetInstrumentPreset(h, inst.key, -1, 0)
            }
            newRoutes.remove(inst.key)
            newPresets.remove(inst.key)
        }
        saveMixPrefs(newRoutes, newPresets)
        _state.update {
            it.copy(
                routes = newRoutes,
                presets = newPresets,
                status = if (h != 0L) parseStatusJson(AmbientNative.nativeStatusJson(h), it.genre, it.intensity) else it.status,
            )
        }
    }

    suspend fun importSoundFont(uri: Uri): Result<String> {
        if (!AmbientNative.isLoaded) return Result.failure(IllegalStateException("Audio library not loaded"))
        ensureInitialized()
        val h = ensureHandle()
        if (h == 0L) return Result.failure(IllegalStateException("Native engine failed to initialize"))

        val rawName = queryDisplayName(uri)?.substringAfterLast('/')?.substringAfterLast('\\')
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: "soundfont.sf2"
        val cleanName = if (rawName.lowercase(Locale.ROOT).endsWith(".sf2")) rawName else "$rawName.sf2"

        soundFontsDir.mkdirs()
        val part = File(soundFontsDir, "$cleanName.part")
        val dest = File(soundFontsDir, cleanName)
        try {
            appContext.contentResolver.openInputStream(uri)?.use { input ->
                part.outputStream().use { output -> input.copyTo(output) }
            } ?: return Result.failure(IOException("Couldn't open selected file"))

            val inspect = parseInspectJson(AmbientNative.nativeInspectSoundFontJson(part.absolutePath))
            if (inspect.isFailure) {
                part.delete()
                val msg = inspect.exceptionOrNull()?.message ?: "Invalid SoundFont (.sf2)"
                _state.update { it.copy(error = "Couldn't import SoundFont: $msg") }
                return Result.failure(IllegalStateException(msg))
            }

            if (dest.exists()) dest.delete()
            if (!part.renameTo(dest)) {
                part.copyTo(dest, overwrite = true)
                part.delete()
            }

            val preload = parseKeyResultJson(AmbientNative.nativePreloadSoundFont(h, dest.absolutePath))
            if (preload.isFailure) {
                val msg = preload.exceptionOrNull()?.message ?: "Couldn't load SoundFont"
                dest.delete()
                _state.update { it.copy(error = "Couldn't import SoundFont: $msg") }
                return Result.failure(IllegalStateException(msg))
            }

            val discovered = synchronized(handleLock) { scanSoundFontsLocked() }
            val imported = discovered.firstOrNull { it.fileName == cleanName }
            val cat = imported?.catalog
            val newRoutes = _state.value.routes.toMutableMap()
            val newPresets = _state.value.presets.toMutableMap()
            var activeDefault = _state.value.defaultSoundFont

            val matchedInsts = if (cat != null) {
                AmbientInstrument.entries.filter { cat.matchedFor(it) != null }
            } else emptyList()

            var noticeText = "Imported ${dest.nameWithoutExtension}"
            if (cat != null && !cat.isGm && matchedInsts.isNotEmpty() && (activeDefault != null || discovered.any { it.fileName != cleanName && it.catalog?.isGm == true })) {
                if (activeDefault == null) {
                    val gm = discovered.firstOrNull { it.fileName != cleanName && it.catalog?.isGm == true }
                    if (gm != null && parseKeyResultJson(AmbientNative.nativeLoadSoundFont(h, gm.file.absolutePath)).isSuccess) {
                        activeDefault = gm.fileName
                        prefs.edit().putString(KEY_DEFAULT_SF, gm.fileName).apply()
                    }
                }
                for (inst in matchedInsts) {
                    AmbientNative.nativeSetInstrumentRoute(h, inst.key, 2, cleanName)
                    AmbientNative.nativeSetInstrumentPreset(h, inst.key, -1, 0)
                    newRoutes[inst.key] = AmbientRoute.SoundFont(cleanName)
                    newPresets.remove(inst.key)
                }
                saveMixPrefs(newRoutes, newPresets)
                noticeText = "Imported ${dest.nameWithoutExtension} (${cat.shortTag}) · auto-routed to ${matchedInsts.joinToString(", ") { it.label }}"
            } else if (activeDefault == null || (cat?.isGm == true)) {
                if (parseKeyResultJson(AmbientNative.nativeLoadSoundFont(h, dest.absolutePath)).isSuccess) {
                    activeDefault = cleanName
                    prefs.edit().putString(KEY_DEFAULT_SF, cleanName).apply()
                }
                if (cat != null) noticeText = "Imported ${dest.nameWithoutExtension} (${cat.shortTag})"
            } else if (cat != null) {
                noticeText = "Imported ${dest.nameWithoutExtension} (${cat.shortTag})"
            }

            _state.update {
                it.copy(
                    soundFonts = discovered,
                    defaultSoundFont = activeDefault,
                    routes = newRoutes,
                    presets = newPresets,
                    error = null,
                    notice = noticeText,
                    status = parseStatusJson(AmbientNative.nativeStatusJson(h), it.genre, it.intensity),
                )
            }
            return Result.success(noticeText)
        } catch (t: Throwable) {
            part.delete()
            val msg = t.message ?: "Import failed"
            _state.update { it.copy(error = "Couldn't import SoundFont: $msg") }
            return Result.failure(t)
        }
    }

    fun removeSoundFont(fileName: String) {
        if (!AmbientNative.isLoaded) return
        scope.launch {
            ensureInitialized()
            val h = ensureHandle()
            if (h == 0L) return@launch

            val target = File(soundFontsDir, fileName)
            val canonParent = runCatching { target.canonicalFile.parentFile }.getOrNull()
            val canonDir = runCatching { soundFontsDir.canonicalFile }.getOrNull()
            if (canonParent == null || canonDir == null || canonParent != canonDir || !target.isFile) {
                _state.update { it.copy(error = "Refusing to remove SoundFont outside Studio library") }
                return@launch
            }

            AmbientNative.nativeUnloadSoundFont(h, fileName)
            if (!target.delete()) {
                _state.update { it.copy(error = "Couldn't delete $fileName") }
                return@launch
            }

            val wasDefault = _state.value.defaultSoundFont == fileName
            val newRoutes = _state.value.routes.toMutableMap()
            val newPresets = _state.value.presets.toMutableMap()
            for (inst in AmbientInstrument.entries) {
                if (newRoutes[inst.key] == AmbientRoute.SoundFont(fileName)) {
                    newRoutes.remove(inst.key)
                    newPresets.remove(inst.key)
                    AmbientNative.nativeSetInstrumentRoute(h, inst.key, 0, "")
                    AmbientNative.nativeSetInstrumentPreset(h, inst.key, -1, 0)
                } else if (wasDefault && (newRoutes[inst.key] ?: AmbientRoute.Default) == AmbientRoute.Default) {
                    newPresets.remove(inst.key)
                    AmbientNative.nativeSetInstrumentPreset(h, inst.key, -1, 0)
                }
            }
            saveMixPrefs(newRoutes, newPresets)

            val discovered = synchronized(handleLock) { scanSoundFontsLocked() }
            var nextDefault = _state.value.defaultSoundFont
            if (wasDefault) {
                val fallback = discovered.firstOrNull { it.catalog?.isGm == true } ?: discovered.firstOrNull()
                if (fallback != null && parseKeyResultJson(AmbientNative.nativeLoadSoundFont(h, fallback.file.absolutePath)).isSuccess) {
                    nextDefault = fallback.fileName
                    prefs.edit().putString(KEY_DEFAULT_SF, fallback.fileName).apply()
                } else {
                    nextDefault = null
                    AmbientNative.nativeSetDefaultSoundFont(h, "")
                    prefs.edit().remove(KEY_DEFAULT_SF).apply()
                }
            }

            val label = target.nameWithoutExtension
            _state.update {
                it.copy(
                    soundFonts = discovered,
                    defaultSoundFont = nextDefault,
                    routes = newRoutes,
                    presets = newPresets,
                    error = null,
                    notice = "Removed $label",
                    status = parseStatusJson(AmbientNative.nativeStatusJson(h), it.genre, it.intensity),
                )
            }
        }
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    fun clearNotice() {
        _state.update { it.copy(notice = null) }
    }

    fun play() {
        if (!AmbientNative.isLoaded) {
            _state.update { it.copy(error = "Background audio native library isn't available on this build") }
            return
        }
        onWillPlay?.invoke()
        val granted = audioManager.requestAudioFocus(focusRequest)
        if (granted != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return
        ducked = false
        pausedByFocusLoss = false

        ensureHandle()
        scope.launch { ensureInitialized() }

        synchronized(this) {
            if (shouldRender && playbackThread?.isAlive == true) {
                _state.update { it.copy(active = true, playing = true) }
                startForegroundService()
                return
            }
            shouldRender = true
            registerNoisyReceiver()
            _state.update { it.copy(active = true, playing = true, error = null) }
            val t = Thread(::renderLoop, "LocalBeat-Ambient").apply { isDaemon = true }
            playbackThread = t
            t.start()
        }
        startForegroundService()
    }

    fun pause() {
        pausedByFocusLoss = false
        pauseInternal(keepFocusRequest = false)
    }

    private fun pauseInternal(keepFocusRequest: Boolean) {
        synchronized(this) {
            shouldRender = false
            playbackThread = null
            unregisterNoisyReceiver()
        }
        if (!keepFocusRequest) {
            audioManager.abandonAudioFocusRequest(focusRequest)
        }
        _state.update { it.copy(playing = false) }
    }

    fun togglePlay() {
        if (_state.value.playing) pause() else play()
    }

    /** Stops playback, clears the active top-bar strip, and shuts down the foreground service. */
    fun stop() {
        pause()
        _state.update { it.copy(active = false, playing = false) }
        appContext.stopService(Intent(appContext, AmbientService::class.java))
    }

    /** Called by library PlaybackService when normal music resumes, keeping the music queue clean. */
    fun deactivate() {
        if (_state.value.active || _state.value.playing) {
            stop()
        }
    }

    private fun startForegroundService() {
        runCatching {
            ContextCompat.startForegroundService(appContext, Intent(appContext, AmbientService::class.java))
        }
    }

    private fun registerNoisyReceiver() {
        if (noisyReceiverRegistered) return
        val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        appContext.registerReceiver(noisyReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        noisyReceiverRegistered = true
    }

    private fun unregisterNoisyReceiver() {
        if (!noisyReceiverRegistered) return
        runCatching { appContext.unregisterReceiver(noisyReceiver) }
        noisyReceiverRegistered = false
    }

    private fun renderLoop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
        val handle = ensureHandle()
        if (handle == 0L) {
            _state.update { it.copy(playing = false, error = "Couldn't start audio engine") }
            return
        }

        val sampleRate = AmbientNative.nativeSampleRate().coerceAtLeast(8000)
        val minBytes = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_FLOAT,
        )
        val bufferBytes = max(minBytes * 2, 16_384)
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .build()
            )
            .setBufferSizeInBytes(bufferBytes)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        val block = FloatArray(RENDER_FLOATS)
        var blocksSinceStatus = 0
        try {
            track.play()
            while (shouldRender) {
                val frames = AmbientNative.nativeRender(handle, block)
                if (frames <= 0) break
                val count = frames * 2
                if (ducked) {
                    for (i in 0 until count) block[i] *= 0.25f
                }
                val written = track.write(block, 0, count, AudioTrack.WRITE_BLOCKING)
                if (written < 0) break
                blocksSinceStatus++
                if (blocksSinceStatus >= STATUS_POLL_BLOCKS) {
                    blocksSinceStatus = 0
                    refreshStatus(handle)
                }
            }
        } catch (_: Throwable) {
            _state.update { it.copy(playing = false) }
        } finally {
            runCatching { track.pause(); track.flush(); track.release() }
        }
    }

    private fun refreshStatus(handle: Long) {
        val cur = _state.value
        val s = parseStatusJson(AmbientNative.nativeStatusJson(handle), cur.genre, cur.intensity)
        _state.update { it.copy(status = s) }
    }

    private fun clearDefaultRoutedPresets(handle: Long, routes: Map<String, AmbientRoute>): Map<String, Pair<Int, Int>> {
        val next = _state.value.presets.toMutableMap()
        var changed = false
        for (inst in AmbientInstrument.entries) {
            if ((routes[inst.key] ?: AmbientRoute.Default) == AmbientRoute.Default && next.containsKey(inst.key)) {
                AmbientNative.nativeSetInstrumentPreset(handle, inst.key, -1, 0)
                next.remove(inst.key)
                changed = true
            }
        }
        if (changed) {
            prefs.edit().putString(KEY_PRESETS, encodePresets(next)).apply()
        }
        return next
    }

    private fun queryDisplayName(uri: Uri): String? =
        runCatching {
            appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment

    private fun saveMixPrefs(routes: Map<String, AmbientRoute>, presets: Map<String, Pair<Int, Int>>) {
        prefs.edit()
            .putString(KEY_ROUTES, encodeRoutes(routes))
            .putString(KEY_PRESETS, encodePresets(presets))
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "localbeat_ambient"
        private const val KEY_GENRE = "genre"
        private const val KEY_INTENSITY = "intensity"
        private const val KEY_DEFAULT_SF = "default_sf"
        private const val KEY_ROUTES = "routes_json"
        private const val KEY_PRESETS = "presets_json"
        private const val RENDER_FLOATS = 2048 // 1024 stereo frames (~21.3 ms @ 48 kHz)
        private const val STATUS_POLL_BLOCKS = 20 // ~425 ms

        private fun decodeRoutes(raw: String?): Map<String, AmbientRoute> {
            if (raw.isNullOrBlank()) return emptyMap()
            val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return emptyMap()
            return buildMap {
                for (k in obj.keys()) {
                    val v = obj.optString(k, "")
                    when {
                        v == "builtin" -> put(k, AmbientRoute.Builtin)
                        v.isNotBlank() -> put(k, AmbientRoute.SoundFont(v))
                    }
                }
            }
        }

        private fun encodeRoutes(routes: Map<String, AmbientRoute>): String {
            val obj = JSONObject()
            for ((k, v) in routes) {
                when (v) {
                    AmbientRoute.Default -> Unit
                    AmbientRoute.Builtin -> obj.put(k, "builtin")
                    is AmbientRoute.SoundFont -> obj.put(k, v.fileName)
                }
            }
            return obj.toString()
        }

        private fun decodePresets(raw: String?): Map<String, Pair<Int, Int>> {
            if (raw.isNullOrBlank()) return emptyMap()
            val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return emptyMap()
            return buildMap {
                for (k in obj.keys()) {
                    val arr = obj.optJSONArray(k) ?: continue
                    if (arr.length() == 2) {
                        put(k, arr.optInt(0) to arr.optInt(1))
                    }
                }
            }
        }

        private fun encodePresets(presets: Map<String, Pair<Int, Int>>): String {
            val obj = JSONObject()
            for ((k, p) in presets) {
                val arr = org.json.JSONArray()
                arr.put(p.first)
                arr.put(p.second)
                obj.put(k, arr)
            }
            return obj.toString()
        }
    }
}
