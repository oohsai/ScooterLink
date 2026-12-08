package dev.hnesslink

import android.content.Context
import android.graphics.Bitmap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

enum class Phase(val label: String) {
    IDLE("Not connected"),
    SCANNING("Scanning…"),
    WAITING("Waiting for the bike (turn the ignition on)"),
    CONNECTING("Connecting…"),
    BONDING("Pairing: accept the Android prompt"),
    SECURING("Key exchange…"),
    ASSIGNING("Setting up buttons…"),
    READY("Ready"),
    FAILED("Stopped (see Diagnostics → Log)"),
}

data class LogLine(val time: Long, val text: String, val isError: Boolean)
data class ScannedDevice(val address: String, val name: String, val rssi: Int, val isHonda: Boolean, val bonded: Boolean)
/** One characteristic in the survey's GATT table. [value] is hex when it could be read. */
data class DumpEntry(
    val service: String,
    val characteristic: String,
    val uuid: String,
    val props: String,
    val value: String?,
    val note: String?,
)

/** A guided button capture: every raw byte received while it is active is counted, none acts. */
data class Capture(val button: Button, val counts: Map<Int, Int> = emptyMap())

data class PressRecord(val time: Long, val raw: Int, val button: Button?, val repeat: Boolean)

data class NavInfo(
    val active: Boolean,
    val text: NavText?,
    val raw: List<String>,
    val icon: Bitmap?,
) {
    companion object { val NONE = NavInfo(false, null, emptyList(), null) }
}

data class MediaInfo(val title: String?, val artist: String?, val playing: Boolean, val app: String?) {
    companion object { val NONE = MediaInfo(null, null, false, null) }
}

data class Settings(
    /** Subscribe to every unknown notifying characteristic (not DFU/HID) and log what arrives. */
    val explore: Boolean = false,
    /** Register RoadSync's colour slots 2-18 (TFT dashes only). */
    val registerColours: Boolean = false,
    /** Send REQUEST_SAB_MODE (0x0A) after setup. The H'ness has one mode, so off by default. */
    val requestPhoneScreen: Boolean = false,
    val keepScreenOn: Boolean = true,
)

/** Process-wide state shared by the service, the notification listener and the UI. */
object AppState {
    val phase = MutableStateFlow(Phase.IDLE)
    val deviceName = MutableStateFlow<String?>(null)
    val devices = MutableStateFlow<List<ScannedDevice>>(emptyList())
    val log = MutableStateFlow<List<LogLine>>(emptyList())
    val presses = MutableStateFlow<List<PressRecord>>(emptyList())
    val rawCounts = MutableStateFlow<Map<Int, Int>>(emptyMap())
    val face = MutableStateFlow(Face.NAVIGATION)
    val nav = MutableStateFlow(NavInfo.NONE)
    val media = MutableStateFlow(MediaInfo.NONE)
    val battery = MutableStateFlow<Int?>(null)
    val learnTarget = MutableStateFlow<Button?>(null)
    val buttonMap = MutableStateFlow(ButtonMap.DEFAULT)
    val settings = MutableStateFlow(Settings())
    val vehicleInfo = MutableStateFlow<Map<String, String>>(emptyMap())
    val gattDump = MutableStateFlow<List<DumpEntry>>(emptyList())
    val facts = MutableStateFlow<Map<String, String>>(emptyMap())
    val capture = MutableStateFlow<Capture?>(null)

    @Volatile private var initialised = false

    fun init(context: Context) {
        if (initialised) return
        initialised = true
        val store = Store(context)
        buttonMap.value = store.buttonMap()
        settings.value = store.settings()
    }

    fun note(text: String, error: Boolean = false) {
        log.update { (it + LogLine(System.currentTimeMillis(), text, error)).takeLast(2000) }
    }

    /** A named fact about this session, listed in the survey report (e.g. security.validation). */
    fun fact(key: String, value: String) { facts.update { it + (key to value) } }

    /** A timestamped marker in the timeline, so button bytes and display changes can be matched up. */
    fun annotate(text: String) = note("📝 MARK: $text")

    fun recordCapture(code: Int) {
        capture.update { c -> c?.copy(counts = c.counts + (code to ((c.counts[code] ?: 0) + 1))) }
    }

    /** Ends the capture and assigns the most frequent byte to the button. Returns a summary. */
    fun finishCapture(save: (ButtonMap) -> Unit): String {
        val c = capture.value ?: return "No capture running."
        capture.value = null
        val seen = c.counts.entries.sortedByDescending { it.value }
        if (seen.isEmpty()) return "No bytes seen for ${c.button.label}: nothing changed."
        val best = seen.first()
        val map = buttonMap.value.learn(best.key, c.button)
        buttonMap.value = map
        save(map)
        val summary = "${c.button.label} = 0x%02X (seen ${best.value}x; all bytes: %s)".format(
            best.key, seen.joinToString { "0x%02X×%d".format(it.key, it.value) })
        annotate("captured $summary")
        return summary
    }

    fun recordPress(record: PressRecord) {
        presses.update { (listOf(record) + it).take(200) }
        if (!record.repeat) rawCounts.update { it + (record.raw to ((it[record.raw] ?: 0) + 1)) }
    }
}

/** Bridge so the UI can reach the running client. */
object Ble {
    @Volatile var client: SabClient? = null
}
