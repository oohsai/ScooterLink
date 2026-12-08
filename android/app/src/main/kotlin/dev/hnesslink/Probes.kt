package dev.hnesslink

/**
 * Display probes: the only commands this app ever writes to Data.ControlPoint besides the standard
 * RoadSync button setup. Each is sent one at a time, after an explicit confirmation, and the bike's
 * receipt is logged. They use no colour slots above the two built-in ones (0 white, 1 black).
 *
 * Why this is gated: on the PCX, sending a drawn screen together with out-of-range colour slots left
 * the dash unable to show the phone screen until its pairing was deleted and redone. That was
 * recoverable, but it is the reason these are opt-in and tiny.
 */
data class Probe(
    val id: String,
    val title: String,
    val detail: String,
    val build: (requestId: Int) -> ByteArray,
)

object Probes {
    private fun b(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    /** Standard SAB "request phone screen" (0x0A). Known and harmless on the PCX. */
    val requestPhoneScreen = Probe(
        id = "phone-screen",
        title = "Request phone screen (0x0A)",
        detail = "The standard RoadSync request. A segment display may answer with a refusal; that is useful too.",
    ) { id -> b(Sab.Data.REQUEST_SAB_MODE, id) }

    /**
     * Smallest possible live screen, header "HI" only: black header and body (slot 1), white text
     * (slot 0), no icons, no lines. Same layout as the iOS LiveScreen.encode, 15 bytes.
     */
    val minimalLiveScreen = Probe(
        id = "live-hi",
        title = "Minimal text screen: \"HI\"",
        detail = "Header-only screen using only the built-in black/white. Tells us whether this display accepts " +
            "text screens at all (look at the display, and read the receipt in the log).",
    ) { id -> b(0x01, id, 0x01, 0x02, 'H'.code, 'I'.code, 0x00, 0x02, 0x01, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00) }

    val all = listOf(requestPhoneScreen, minimalLiveScreen)
}
