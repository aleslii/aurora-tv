package com.aurora.tv

/** Elemento de la biblioteca (película, serie, temporada, episodio, libro, canal). */
data class Item(
    val id: String,
    val name: String,
    val type: String,
    val year: Int? = null,
    val overview: String = "",
    val imageTag: String? = null,
    val backdropTag: String? = null,
    val seriesName: String? = null,
    val indexNumber: Int? = null,
    val parentIndexNumber: Int? = null,
    val runTimeTicks: Long? = null,
    val officialRating: String? = null,
    val communityRating: Double? = null,
    val channelNumber: String? = null,
    val container: String? = null,
    val genres: List<String> = emptyList(),
    val resumeTicks: Long = 0L,
    val played: Boolean = false
)

/** Datos técnicos de la fuente que se va a reproducir. */
data class MediaSource(
    val id: String,
    val container: String?,
    val path: String?,
    val protocol: String?,
    val supportsDirectPlay: Boolean,
    val liveStreamId: String?,
    val bitrate: Long?,
    val videoCodec: String?,
    val width: Int?,
    val height: Int?,
    val frameRate: Double?,
    val videoRangeType: String?,
    val bitDepth: Int?,
    val audioCodec: String?,
    val audioChannels: Int?,
    val audioProfile: String?
) {
    val resolutionLabel: String
        get() = when {
            (width ?: 0) >= 3800 || (height ?: 0) >= 2100 -> "4K"
            (width ?: 0) >= 1900 || (height ?: 0) >= 1000 -> "1080p"
            (width ?: 0) >= 1200 || (height ?: 0) >= 700 -> "720p"
            width != null -> "SD"
            else -> ""
        }
    val hdrLabel: String
        get() = when (videoRangeType?.uppercase()) {
            null, "", "SDR", "UNKNOWN" -> ""
            "HDR10" -> "HDR10"
            "HDR10PLUS" -> "HDR10+"
            "HLG" -> "HLG"
            else -> if (videoRangeType.uppercase().startsWith("DOVI")) "Dolby Vision" else videoRangeType
        }
}

/** Canal de una lista IPTV (M3U). */
data class M3uChannel(val name: String, val url: String, val group: String, val logo: String?)
