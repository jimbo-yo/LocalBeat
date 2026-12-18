package com.jimboyo.localbeat.ambient

/**
 * Direct JNI bindings to `liblocalbeat_ambient.so` (`ambient-android/src/lib.rs`).
 *
 * Notice `nativeRender` fills a pre-allocated Kotlin `FloatArray` in place on the
 * audio thread with zero per-block allocations.
 */
object AmbientNative {
    val isLoaded: Boolean = try {
        System.loadLibrary("localbeat_ambient")
        true
    } catch (_: UnsatisfiedLinkError) {
        false
    }

    @JvmStatic external fun nativeSampleRate(): Int
    @JvmStatic external fun nativeCreate(genreId: Int, intensity: Float): Long
    @JvmStatic external fun nativeDestroy(handle: Long)
    @JvmStatic external fun nativeSetGenre(handle: Long, genreId: Int)
    @JvmStatic external fun nativeSetIntensity(handle: Long, intensity: Float)
    @JvmStatic external fun nativeNextVariation(handle: Long)
    @JvmStatic external fun nativeSetUseSoundFont(handle: Long, enabled: Boolean)
    @JvmStatic external fun nativeRender(handle: Long, out: FloatArray): Int
    @JvmStatic external fun nativeStatusJson(handle: Long): String
    @JvmStatic external fun nativeLoadSoundFont(handle: Long, path: String): String
    @JvmStatic external fun nativePreloadSoundFont(handle: Long, path: String): String
    @JvmStatic external fun nativeSetDefaultSoundFont(handle: Long, key: String)
    @JvmStatic external fun nativeUnloadSoundFont(handle: Long, key: String)
    @JvmStatic external fun nativeClearSoundFont(handle: Long)
    @JvmStatic external fun nativeSetInstrumentRoute(handle: Long, instKey: String, mode: Int, sfKey: String)
    @JvmStatic external fun nativeSetInstrumentPreset(handle: Long, instKey: String, bank: Int, patch: Int)
    @JvmStatic external fun nativeInspectSoundFontJson(path: String): String
    @JvmStatic external fun nativeSetSoundLayer(handle: Long, layerKey: String, level: Float)
    @JvmStatic external fun nativeSetSoundscapePreset(handle: Long, presetKey: String)
    @JvmStatic external fun nativeSetBackdropLevel(handle: Long, level: Float)
    @JvmStatic external fun nativeSoundscapeJson(handle: Long): String
}
