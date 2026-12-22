package com.jimboyo.localbeat.playback

/** What the music server sends: the original of a CD rip, or 160 kbps Opus. */
enum class StreamFormat { OPUS, FLAC }

/** Where the sound goes, as far as streaming quality cares. */
enum class StreamOutput {
    WIRED,
    ANDROID_AUTO,
    /** Bluetooth or the phone's speaker: FLAC would make no audible difference. */
    OTHER,
}

data class StreamNetwork(
    /** Mobile data, or metered Wi-Fi such as a hotspot. */
    val metered: Boolean = false,
    val roaming: Boolean = false,
    /** Android's Data Saver is on. */
    val dataSaver: Boolean = false,
)

/** The quality rule: which format a song that's about to load should come in. */
fun streamFormat(
    /** Only CD rips have a FLAC original on the music server. */
    cdRip: Boolean,
    output: StreamOutput,
    network: StreamNetwork,
    flacOnMobileData: Boolean,
): StreamFormat = when {
    !cdRip || output == StreamOutput.OTHER || network.roaming -> StreamFormat.OPUS
    network.metered && (network.dataSaver || !flacOnMobileData) -> StreamFormat.OPUS
    else -> StreamFormat.FLAC
}

/**
 * What to load given what's already on the phone whole: the [wanted] format, unless
 * only the other one is there and the server is [outOfReach].
 */
fun formatToLoad(wanted: StreamFormat, outOfReach: Boolean, cached: (StreamFormat) -> Boolean): StreamFormat {
    if (!outOfReach || cached(wanted)) return wanted
    return StreamFormat.entries.firstOrNull { it != wanted && cached(it) } ?: wanted
}
