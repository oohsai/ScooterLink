package dev.hnesslink

data class NavText(
    val instruction: String?,
    val distance: String?,
    val eta: String?,
    val remaining: String?,
)

/**
 * Best-effort split of Google Maps' navigation notification into instruction / distance / ETA.
 * Maps does not publish a format, so this is heuristic: the raw fields are always kept and
 * shown in Diagnostics so the parser can be adjusted from real notifications.
 */
object NavParser {
    private val distanceRe = Regex("""(?i)\b\d+(?:[.,]\d+)?\s?(?:km|m|mi|ft|yd)\b""")
    private val clockRe = Regex("""(?i)\b\d{1,2}:\d{2}(?:\s?[ap]m)?\b""")
    private val durationRe = Regex("""(?i)\b\d+\s?(?:h|hr|hrs|hour|hours)(?:\s?\d+\s?min)?\b|\b\d+\s?min\b""")
    private val separators = Regex("""\s*[•·|]\s*|\n""")

    /** [fields] in priority order: title, text, subText, bigText. */
    fun parse(fields: List<String?>): NavText {
        val pieces = fields.filterNotNull().flatMap { it.split(separators) }.map { it.trim() }
            .filter { it.isNotEmpty() }.distinct()
        val head = fields.take(2).filterNotNull().flatMap { it.split(separators) }.map { it.trim() }

        val distance = head.firstNotNullOfOrNull { distanceRe.find(it)?.value }
        val eta = pieces.firstNotNullOfOrNull { clockRe.find(it)?.value }
        val duration = pieces.firstNotNullOfOrNull { durationRe.find(it)?.value }
        val tripDistance = pieces.filter { it !in head }.firstNotNullOfOrNull { distanceRe.find(it)?.value }
        val remaining = listOfNotNull(duration, tripDistance).joinToString(" · ").ifEmpty { null }

        val instruction = head.firstOrNull { piece ->
            val rest = piece.replace(distanceRe, "").replace(clockRe, "").replace(durationRe, "")
                .replace(Regex("""(?i)\bin\b"""), "").trim(' ', '-', ',', '.')
            rest.length > 2
        }?.let { piece ->
            // "Turn left in 200 m" -> keep the words, drop the number
            piece.replace(distanceRe, "").replace(Regex("""\s{2,}"""), " ").trim()
                .replace(Regex("""(?i)\s+in$"""), "").ifEmpty { piece }
        }
        return NavText(instruction, distance, eta, remaining)
    }
}
