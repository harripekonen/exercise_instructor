package com.exerciseinstructor.data

data class ParsedYouTubeLink(
    val videoId: String,
    val startSeconds: Int = 0
)

/**
 * Parses standard YouTube URLs, Shorts links, youtu.be links, or bare 11-char video IDs,
 * extracting an optional timestamp (?t=90, ?t=1m30s, ?start=45).
 */
object YouTubeUrlParser {
    private val videoIdRegex = Regex("^[a-zA-Z0-9_-]{11}$")
    private val urlPatterns = listOf(
        Regex("(?:youtube\\.com/watch\\?.*v=)([a-zA-Z0-9_-]{11})"),
        Regex("(?:youtu\\.be/)([a-zA-Z0-9_-]{11})"),
        Regex("(?:youtube\\.com/shorts/)([a-zA-Z0-9_-]{11})"),
        Regex("(?:youtube\\.com/embed/)([a-zA-Z0-9_-]{11})")
    )
    private val timeParamRegex = Regex("[?&](?:t|start)=([0-9hms]+)")

    fun parse(input: String): ParsedYouTubeLink? {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return null

        if (videoIdRegex.matches(trimmed)) {
            return ParsedYouTubeLink(videoId = trimmed, startSeconds = 0)
        }

        val id = urlPatterns.firstNotNullOfOrNull { regex ->
            regex.find(trimmed)?.groupValues?.getOrNull(1)
        } ?: return null

        val startSeconds = timeParamRegex.find(trimmed)
            ?.groupValues
            ?.getOrNull(1)
            ?.let(::parseTimeSpec)
            ?: 0

        return ParsedYouTubeLink(videoId = id, startSeconds = startSeconds)
    }

    internal fun parseTimeSpec(raw: String): Int {
        raw.toIntOrNull()?.let { return it.coerceAtLeast(0) }
        var total = 0
        val regex = Regex("(\\d+)([hms])")
        regex.findAll(raw.lowercase()).forEach { match ->
            val value = match.groupValues[1].toIntOrNull() ?: 0
            when (match.groupValues[2]) {
                "h" -> total += value * 3600
                "m" -> total += value * 60
                "s" -> total += value
            }
        }
        return total.coerceAtLeast(0)
    }
}
