package dev.hnesslink

/** What the rider calls the physical switches on the H'ness handlebar. */
enum class Button(val label: String) {
    UP("Up"), DOWN("Down"), NEXT("Next"), PREVIOUS("Previous"),
    SELECT("Select"), BACK("Back"), MUTE("Mute"), MENU("Menu");
}

/**
 * Raw button byte -> logical button. The defaults are the PCX codes; the H'ness codes are not
 * known yet, so every code can be re-learned from the Diagnostics screen.
 */
data class ButtonMap(val codes: Map<Int, Button>) {
    fun lookup(code: Int): Button? = codes[code]

    /** [code] now means [button]; any older codes for that button are dropped. */
    fun learn(code: Int, button: Button): ButtonMap =
        ButtonMap(codes.filterValues { it != button } + (code to button))

    fun serialize(): String = codes.entries.sortedBy { it.key }.joinToString(",") { "${it.key}:${it.value.name}" }

    companion object {
        val DEFAULT = ButtonMap(
            mapOf(
                1 to Button.PREVIOUS, 2 to Button.NEXT, 3 to Button.BACK, 4 to Button.SELECT,
                5 to Button.UP, 6 to Button.DOWN, 7 to Button.MUTE, 8 to Button.MENU,
            ),
        )

        fun parse(text: String?): ButtonMap {
            if (text.isNullOrBlank()) return DEFAULT
            val map = text.split(',').mapNotNull { part ->
                val (c, n) = part.split(':').takeIf { it.size == 2 } ?: return@mapNotNull null
                val code = c.toIntOrNull() ?: return@mapNotNull null
                val button = Button.entries.firstOrNull { it.name == n } ?: return@mapNotNull null
                code to button
            }.toMap()
            return if (map.isEmpty()) DEFAULT else ButtonMap(map)
        }
    }
}

sealed interface PressEvent {
    val code: Int
    data class Press(override val code: Int) : PressEvent
    data class Repeat(override val code: Int) : PressEvent
}

/**
 * Holding a button makes the bike repeat the byte every ~0.2-0.4 s (PCX-confirmed). The first
 * byte is a Press; same-code bytes inside [repeatWindowMs] are Repeats.
 */
class PressDecoder(private val repeatWindowMs: Long = 450) {
    private var lastCode = -1
    private var lastAt = Long.MIN_VALUE / 2

    fun onRaw(code: Int, nowMs: Long): PressEvent {
        val repeat = code == lastCode && nowMs - lastAt < repeatWindowMs
        lastCode = code
        lastAt = nowMs
        return if (repeat) PressEvent.Repeat(code) else PressEvent.Press(code)
    }
}
