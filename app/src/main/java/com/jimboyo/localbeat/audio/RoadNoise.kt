package com.jimboyo.localbeat.audio

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Road noise compression: how much the quiet parts of a song are lifted and the
 * loud ones held, so music stays audible in a car. Starting values, to be tuned
 * by ear on the road.
 */
enum class RoadNoise(
    val label: String,
    /** Louder than this (dB, a full-scale sine being 0) is turned down… */
    val thresholdDb: Double,
    /** …to 1/[ratio] of how far it is over. */
    val ratio: Double,
    /** Then everything is raised by this much. */
    val boostDb: Double,
) {
    OFF("Off", 0.0, 1.0, 0.0),
    LOW("Low", -24.0, 2.0, 4.0),
    HIGH("High", -30.0, 3.0, 8.0);

    fun next(): RoadNoise = entries[(ordinal + 1) % entries.size]
}

/** The setting, and whether Android Auto switches it on for the drive. */
data class RoadNoiseState(
    val level: RoadNoise = RoadNoise.OFF,
    /** Turn on when Android Auto connects, off again when it disconnects. */
    val auto: Boolean = false,
    /** The level Android Auto turns on: the one used last. */
    val lastOn: RoadNoise = RoadNoise.HIGH,
    /** On only because Android Auto connected, so it goes off with it. */
    val onForCar: Boolean = false,
) {
    fun choose(l: RoadNoise) = copy(
        level = l,
        lastOn = if (l == RoadNoise.OFF) lastOn else l,
        onForCar = onForCar && l != RoadNoise.OFF,
    )

    fun inCar(connected: Boolean): RoadNoiseState = when {
        connected && auto && level == RoadNoise.OFF -> copy(level = lastOn, onForCar = true)
        !connected && onForCar -> copy(level = RoadNoise.OFF, onForCar = false)
        else -> this
    }
}

/** Keeps [RoadNoiseState] across restarts. */
class RoadNoiseStore(context: Context) {
    private val prefs = context.getSharedPreferences("roadNoise", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(
        RoadNoiseState(
            level = levelOr(prefs.getString("level", null), RoadNoise.OFF),
            auto = prefs.getBoolean("auto", false),
            lastOn = levelOr(prefs.getString("lastOn", null), RoadNoise.HIGH),
            onForCar = prefs.getBoolean("onForCar", false),
        ),
    )
    val state: StateFlow<RoadNoiseState> = _state.asStateFlow()

    fun choose(level: RoadNoise) = save(_state.value.choose(level))
    fun setAuto(on: Boolean) = save(_state.value.copy(auto = on))
    /** Android Auto connected or disconnected. */
    fun inCar(connected: Boolean) = save(_state.value.inCar(connected))

    private fun save(s: RoadNoiseState) {
        if (s == _state.value) return
        _state.value = s
        prefs.edit {
            putString("level", s.level.name)
            putBoolean("auto", s.auto)
            putString("lastOn", s.lastOn.name)
            putBoolean("onForCar", s.onForCar)
        }
    }

    private fun levelOr(name: String?, default: RoadNoise) = RoadNoise.entries.firstOrNull { it.name == name } ?: default
}
