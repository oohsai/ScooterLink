package dev.hnesslink

/** Everything the report needs, as plain data so it can be built and tested without Android. */
data class SurveyInput(
    val generatedAt: String,
    val app: String,
    val phone: String,
    val bikeName: String?,
    val phase: String,
    val vehicleInfo: Map<String, String>,
    val facts: Map<String, String>,
    val dump: List<DumpEntry>,
    val buttonMap: String,
    val rawCounts: Map<Int, Int>,
    val settings: String,
    val navRaw: List<String>,
    val media: String?,
    val log: List<String>,
)

/** One plain-text file with everything learned about the bike in a session. Bike address omitted. */
object SurveyReport {
    private val pcxReference = mapOf(
        "VehicleType" to "01", "DisplayCapability" to "07", "SwitchType" to "00",
        "CategoryId" to "01", "SeriesCode" to "AE 05", "DestinationId" to "00",
    )

    fun ascii(hex: String): String? {
        val bytes = hex.trim().split(' ').mapNotNull { it.toIntOrNull(16) }
        if (bytes.isEmpty() || bytes.size != hex.trim().split(' ').size) return null
        val body = bytes.takeWhile { it != 0 }
        if (body.isEmpty() || body.any { it < 0x20 || it > 0x7E }) return null
        return "\"" + body.map { it.toChar() }.joinToString("") + "\""
    }

    fun build(i: SurveyInput): String = buildString {
        fun section(title: String) { append("\n== ").append(title).append(" ==\n") }

        append("HNESSLINK SURVEY REPORT v1\n")
        append("generated: ").append(i.generatedAt).append('\n')
        append("app: ").append(i.app).append('\n')
        append("phone: ").append(i.phone).append('\n')
        append("bike: ").append(i.bikeName ?: "(none)").append(" (address omitted)\n")
        append("state: ").append(i.phase).append('\n')

        section("Vehicle information (this bike vs the PCX 2025 reference)")
        if (i.vehicleInfo.isEmpty()) append("not read\n")
        for ((name, value) in i.vehicleInfo) {
            append("%-18s %-8s PCX: %s\n".format(name, value, pcxReference[name] ?: "?"))
        }

        section("Security and setup")
        if (i.facts.isEmpty()) append("nothing recorded\n")
        for ((k, v) in i.facts.toSortedMap()) append("$k: $v\n")

        section("GATT table (every service and characteristic, with values where readable)")
        if (i.dump.isEmpty()) append("not read\n")
        var lastService: String? = null
        for (e in i.dump) {
            if (e.service != lastService) { append(e.service).append('\n'); lastService = e.service }
            append("  ").append(e.characteristic).append(" [").append(e.props).append("] ").append(e.uuid)
            e.value?.let { append("\n      = ").append(it); ascii(it)?.let { text -> append("  ").append(text) } }
            e.note?.let { append("\n      ").append(it) }
            append('\n')
        }

        section("Buttons")
        append("map (byte:button): ").append(i.buttonMap).append('\n')
        if (i.rawCounts.isEmpty()) append("no button bytes seen\n")
        for ((code, n) in i.rawCounts.toSortedMap()) append("byte 0x%02X seen %d time(s)\n".format(code, n))

        section("Settings used")
        append(i.settings).append('\n')

        section("Google Maps notification and media session (phone side)")
        append(if (i.navRaw.isEmpty()) "no navigation notification seen\n" else i.navRaw.joinToString("\n") + "\n")
        append("media: ").append(i.media ?: "none").append('\n')

        section("Timeline (marks, button bytes, receipts, errors)")
        append(if (i.log.isEmpty()) "empty\n" else i.log.joinToString("\n") + "\n")
    }
}
