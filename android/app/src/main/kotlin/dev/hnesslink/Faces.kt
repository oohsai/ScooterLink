package dev.hnesslink

/** The screens on the phone. The H'ness cluster cannot draw custom screens, so faces live here. */
enum class Face(val label: String) {
    NAVIGATION("Navigation"), MUSIC("Music"), STATUS("Bike");

    fun next(): Face = entries[(ordinal + 1) % entries.size]
}

sealed interface Command {
    data object PlayPause : Command
    data object Next : Command
    data object Previous : Command
    data object VolumeUp : Command
    data object VolumeDown : Command
    data object NextFace : Command
}

/**
 * Turns presses into commands. Single presses act at once, except Up/Down, which wait
 * [comboWindowMs] so that Up+Down together can mean "next face" instead of two volume steps.
 */
class FaceEngine(private val comboWindowMs: Long = 350) {
    private var pending: Pair<Button, Long>? = null

    fun onPress(button: Button?, nowMs: Long): List<Command> {
        val out = mutableListOf<Command>()
        pending?.let { (first, at) ->
            pending = null
            if (button != null && button != first && button in COMBO && nowMs - at <= comboWindowMs) {
                return listOf(Command.NextFace)
            }
            out += action(first)
        }
        if (button == null) return out
        if (button in COMBO) {
            pending = button to nowMs
            return out
        }
        out += action(button)
        return out
    }

    /** Call about [comboWindowMs] after a combo-eligible press to release a waiting single press. */
    fun onTick(nowMs: Long): List<Command> {
        val (button, at) = pending ?: return emptyList()
        if (nowMs - at < comboWindowMs) return emptyList()
        pending = null
        return action(button)
    }

    /** Held Up/Down repeat the volume step; other buttons ignore repeats. */
    fun onRepeat(button: Button?, @Suppress("UNUSED_PARAMETER") nowMs: Long): List<Command> {
        if (button == null || button !in COMBO) return emptyList()
        val out = mutableListOf<Command>()
        pending?.let { pending = null; out += action(it.first) }
        out += action(button)
        return out
    }

    private fun action(b: Button): List<Command> = when (b) {
        Button.SELECT, Button.BACK -> listOf(Command.PlayPause)
        Button.NEXT -> listOf(Command.Next)
        Button.PREVIOUS -> listOf(Command.Previous)
        Button.UP -> listOf(Command.VolumeUp)
        Button.DOWN -> listOf(Command.VolumeDown)
        Button.MUTE, Button.MENU -> emptyList()
    }

    companion object {
        val COMBO = setOf(Button.UP, Button.DOWN)
    }
}
