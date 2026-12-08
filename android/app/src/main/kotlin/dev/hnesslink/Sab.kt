package dev.hnesslink

import java.util.UUID

private fun uuid(s: String): UUID = UUID.fromString(s)

/** Standard 16-bit Bluetooth SIG UUID. */
fun sigUuid(short: Int): UUID = uuid(String.format("0000%04x-0000-1000-8000-00805f9b34fb", short))

fun ByteArray.hex(): String = joinToString(" ") { "%02X".format(it) }

/**
 * Honda RoadSync ("SAB") BLE protocol constants. Same UUIDs as the PCX protocol in
 * docs/PROTOCOL.md; the H'ness advertises the same five services (docs/HNESS.md).
 */
object Sab {
    object Security {
        val service = uuid("592C1017-9C7B-4A35-ABA6-F268592FB8FC")
        val controlPoint = uuid("4FA28B27-6938-48F8-980E-7C7C9ACC6C1E")
        val dataSource = uuid("EBB3656F-03A5-44CE-A22C-70CFCCF5E247")
        val status = uuid("A65B7152-589E-4933-A426-8F729BFAD439")
        const val SECURE_EXCHANGE = 0x02
        const val VALIDATION = 0x03
    }

    object Data {
        val service = uuid("8536E103-6771-4D4B-9702-287CB5E1340F")
        val controlPoint = uuid("D2E23443-F1AD-4293-A70B-A9FD163F7B00")
        val buttons = uuid("6C060578-D1D9-460A-B86F-EB97F01B2227")
        const val REQUEST_SAB_MODE = 0x0A
    }

    object Assignment {
        val service = uuid("F0746E98-61D6-4570-BE7E-7635C65C21CB")
        val control = uuid("4F5FBE6B-474B-4820-833F-95BFBF525D9F")
        val END = byteArrayOf(0x03)
    }

    object VehicleInfo {
        val service = uuid("4D87B1EA-528B-4798-B002-E2E1442A2E86")
        val characteristics: List<Pair<UUID, String>> = listOf(
            uuid("5738696D-45B3-475F-81D8-CC685D56EC18") to "VehicleType",
            uuid("0AD39E0B-B78D-4252-9917-1AA31A915DA7") to "DisplayCapability",
            uuid("DDD14E97-636D-4338-A798-94CF7CE13667") to "SwitchType",
            uuid("3F033888-0211-472E-9405-6525D4E4DDC7") to "CategoryId",
            uuid("5074E0E8-006F-41AC-AA0F-DE6E4649A830") to "SeriesCode",
            uuid("55F7910B-8CDA-458B-9B54-8A7DA8CD79D4") to "DestinationId",
        )
    }

    /** Firmware update service. NEVER written to or subscribed to by this app. */
    val DFU_SERVICE = uuid("0EA1BD92-5C48-41AD-9B8F-70DA1BD08F35")

    /** Standard HID service: owned by Android, apps cannot use it (BLUETOOTH_PRIVILEGED). */
    val HID_SERVICE = sigUuid(0x1812)
    val BATTERY_LEVEL = sigUuid(0x2A19)
    val CCCD = sigUuid(0x2902)

    val customServices: Set<UUID> =
        setOf(Security.service, Data.service, Assignment.service, VehicleInfo.service)

    fun name(u: UUID): String = names[u]
        ?: VehicleInfo.characteristics.firstOrNull { it.first == u }?.let { "VehicleInfo.${it.second}" }
        ?: ("…" + u.toString().take(8))

    private val names: Map<UUID, String> = mapOf(
        Security.service to "Security",
        Security.controlPoint to "Security.ControlPoint",
        Security.dataSource to "Security.DataSource",
        Security.status to "Security.Status",
        Data.service to "Data",
        Data.controlPoint to "Data.ControlPoint",
        Data.buttons to "Data.Buttons",
        Assignment.service to "Assignment",
        Assignment.control to "Assignment.Control",
        VehicleInfo.service to "VehicleInfo",
        DFU_SERVICE to "DFU (firmware)",
        HID_SERVICE to "HID (Android-owned)",
        BATTERY_LEVEL to "Battery level",
    )
}

/** Function IDs the bike can send as one byte on Data.Buttons (PCX-confirmed; H'ness unverified). */
enum class Function(val code: Int, val label: String) {
    PREVIOUS(1, "Previous"),
    NEXT(2, "Next"),
    BACK(3, "Back"),
    SELECT(4, "Select"),
    VOLUME_UP(5, "Volume +"),
    VOLUME_DOWN(6, "Volume −"),
    MUTE(7, "Mute"),
    MENU(8, "Menu"),
    MODE_SAB(9, "Mode: phone screen"),
    MODE_HU(10, "Mode: bike screen");

    companion object {
        fun fromCode(code: Int): Function? = entries.firstOrNull { it.code == code }
    }
}

/** Button-function registrations written to Assignment.Control at connect. */
object Assignments {
    private fun b(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    private val colors: List<Pair<Int, IntArray>> = listOf(
        2 to intArrayOf(0xD6, 0x47, 0x47), 3 to intArrayOf(0x38, 0xA8, 0x43),
        4 to intArrayOf(0x30, 0x9A, 0x87), 5 to intArrayOf(0x24, 0x73, 0x65), 6 to intArrayOf(0x0B, 0x27, 0x22),
        7 to intArrayOf(0x78, 0x46, 0xA3), 8 to intArrayOf(0x57, 0x32, 0x7A), 9 to intArrayOf(0x27, 0x16, 0x37),
        10 to intArrayOf(0x45, 0x7A, 0xB1), 11 to intArrayOf(0x34, 0x5C, 0x86), 12 to intArrayOf(0x12, 0x1F, 0x2C),
        13 to intArrayOf(0xD8, 0x84, 0x2B), 14 to intArrayOf(0xAA, 0x69, 0x27), 15 to intArrayOf(0x4C, 0x28, 0x0A),
        16 to intArrayOf(0x71, 0x71, 0x71), 17 to intArrayOf(0x4B, 0x4B, 0x4B), 18 to intArrayOf(0x27, 0x27, 0x27),
    )

    /** Same sequence RoadSync sends. Colour slots (2-18) only matter on TFT dashes. */
    fun all(includeColors: Boolean): List<ByteArray> {
        var requestId = 0
        fun id(): Pair<Int, Int> { requestId++; return (requestId and 0xFF) to (requestId shr 8) }
        val list = mutableListOf<ByteArray>()
        run { val (lo, hi) = id(); list += b(1, lo, hi, Function.VOLUME_UP.code, 1, 7, 0x80, 0) }
        run { val (lo, hi) = id(); list += b(1, lo, hi, Function.VOLUME_DOWN.code, 1, 7, 0x81, 0) }
        for (f in listOf(Function.PREVIOUS, Function.NEXT, Function.BACK, Function.SELECT,
            Function.MUTE, Function.MENU, Function.MODE_SAB, Function.MODE_HU)) {
            val (lo, hi) = id()
            list += b(1, lo, hi, f.code, 2)
        }
        if (includeColors) {
            for ((slot, rgb) in colors) {
                val (lo, hi) = id()
                list += b(2, lo, hi, slot, rgb[0], rgb[1], rgb[2])
            }
        }
        return list
    }

    /** AssignmentResult: [command, requestId lo, requestId hi, status, errorPosition?] */
    fun describeResult(d: ByteArray): String {
        if (d.size < 4) return "short result ${d.hex()}"
        return when (val status = d[3].toInt() and 0xFF) {
            1 -> "OK"
            13 -> "already registered (OK)"
            11 -> "INVALID ID"
            12 -> "INVALID PARAMETERS at ${if (d.size > 4) (d[4].toInt() and 0xFF).toString() else "?"}"
            else -> "status $status"
        }
    }

    fun isFailure(d: ByteArray): Boolean {
        if (d.size < 4) return true
        val status = d[3].toInt() and 0xFF
        return status != 1 && status != 13
    }
}

/** Receipt on Data.ControlPoint: [command, requestId, status, errorPosition?]; status 1 = OK. */
fun describeReceipt(d: ByteArray): String {
    if (d.size !in 3..4) return "not a receipt"
    val status = d[2].toInt() and 0xFF
    val command = "command 0x%02X request %d".format(d[0].toInt() and 0xFF, d[1].toInt() and 0xFF)
    return if (status == 1) "$command: accepted"
    else "$command: REFUSED (status $status${if (d.size == 4) ", error at byte ${d[3].toInt() and 0xFF}" else ""})"
}
