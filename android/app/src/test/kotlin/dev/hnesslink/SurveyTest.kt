package dev.hnesslink

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SurveyTest {
    private fun input(dump: List<DumpEntry> = emptyList(), log: List<String> = emptyList()) = SurveyInput(
        generatedAt = "2026-12-08 10:00:00 +0530", app = "HnessLink 0.1", phone = "Samsung test, Android 16",
        bikeName = "HONDA BTU XXXX",
        phase = "Ready",
        vehicleInfo = linkedMapOf("DisplayCapability" to "01", "SeriesCode" to "F5 03"),
        facts = mapOf("security.validation" to "ok (increment 7)", "assignments" to "10 accepted, 0 refused of 10"),
        dump = dump, buttonMap = "1:PREVIOUS,2:NEXT", rawCounts = mapOf(0x0B to 3, 2 to 1),
        settings = "explore=false", navRaw = listOf("title=200 m"), media = "com.spotify.music: Song playing=true",
        log = log,
    )

    @Test fun reportHasEverySectionAndTheBikeComparison() {
        val text = SurveyReport.build(input(
            dump = listOf(
                DumpEntry("Device Information", "…00002a29", "00002a29-0000-1000-8000-00805f9b34fb", "read", "56 69 73 74 65 6F 6E", null),
                DumpEntry("Security", "Security.DataSource", "ebb3656f", "read", null, "skipped: protocol-sensitive"),
            ),
            log = listOf("10:00:01.000 📝 MARK: pressed UP", "10:00:01.250 🔘 BUTTON unknown (0B)"),
        ))
        for (title in listOf("Vehicle information", "Security and setup", "GATT table", "Buttons", "Settings used", "Google Maps", "Timeline")) {
            assertTrue("missing section $title", text.contains("== $title"))
        }
        assertTrue(text.contains("DisplayCapability  01       PCX: 07"))
        assertTrue(text.contains("SeriesCode         F5 03    PCX: AE 05"))
        assertTrue(text.contains("= 56 69 73 74 65 6F 6E  \"Visteon\""))
        assertTrue(text.contains("skipped: protocol-sensitive"))
        assertTrue(text.contains("byte 0x0B seen 3 time(s)"))
        assertTrue(text.contains("security.validation: ok (increment 7)"))
        assertTrue(text.contains("📝 MARK: pressed UP"))
        assertTrue(text.contains("(address omitted)"))
    }

    @Test fun emptySessionStillProducesAReport() {
        val text = SurveyReport.build(input().copy(vehicleInfo = emptyMap(), facts = emptyMap(), rawCounts = emptyMap(), navRaw = emptyList(), media = null))
        assertTrue(text.contains("not read"))
        assertTrue(text.contains("no button bytes seen"))
        assertTrue(text.contains("no navigation notification seen"))
    }

    @Test fun asciiOnlyForPrintableText() {
        assertEquals("\"10.01\"", SurveyReport.ascii("31 30 2E 30 31"))
        assertEquals("\"HONDA BTU\"", SurveyReport.ascii("48 4F 4E 44 41 20 42 54 55 00"))
        assertNull(SurveyReport.ascii("01"))
        assertNull(SurveyReport.ascii("D0 B2 70 FF FE"))
        assertNull(SurveyReport.ascii(""))
    }

    @Test fun captureAssignsTheMostCommonByte() {
        AppState.buttonMap.value = ButtonMap.DEFAULT
        AppState.capture.value = Capture(Button.UP)
        AppState.recordCapture(0x0B); AppState.recordCapture(0x0B); AppState.recordCapture(0x0C)
        var saved: ButtonMap? = null
        val summary = AppState.finishCapture { saved = it }
        assertTrue(summary.contains("Up = 0x0B"))
        assertEquals(Button.UP, AppState.buttonMap.value.lookup(0x0B))
        assertEquals(null, AppState.buttonMap.value.lookup(5))
        assertEquals(AppState.buttonMap.value, saved)
        assertNull(AppState.capture.value)
    }

    @Test fun captureWithNoBytesChangesNothing() {
        AppState.buttonMap.value = ButtonMap.DEFAULT
        AppState.capture.value = Capture(Button.NEXT)
        val summary = AppState.finishCapture { throw AssertionError("must not save") }
        assertTrue(summary.contains("nothing changed"))
        assertEquals(ButtonMap.DEFAULT, AppState.buttonMap.value)
        assertEquals("No capture running.", AppState.finishCapture { })
    }

    @Test fun probesAreTinyAndUseOnlyBuiltInColours() {
        val phone = Probes.requestPhoneScreen.build(7)
        assertEquals(listOf(0x0A, 7), phone.map { it.toInt() and 0xFF })
        val live = Probes.minimalLiveScreen.build(9).map { it.toInt() and 0xFF }
        // Same bytes as the iOS "bare" live screen test, with black (1) instead of orange slots.
        assertEquals(listOf(1, 9, 1, 2, 72, 73, 0, 2, 1, 0, 0, 1, 0, 0, 0), live)
        assertEquals(15, live.size)
        // After [command, id]: header bg, len, 'H', 'I', header text colour, body marker, body bg, 0, 0, content bg, ...
        val body = live.drop(2)
        val colourSlots = listOf(body[0], body[4], body[6], body[9])
        assertEquals(listOf(1, 0, 1, 1), colourSlots)
        assertFalse("no colour slot above 1", colourSlots.any { it > 1 })
        assertEquals(2, Probes.all.size)
    }

    @Test fun receiptDescriptions() {
        assertEquals("command 0x01 request 9: accepted", describeReceipt(byteArrayOf(1, 9, 1)))
        assertTrue(describeReceipt(byteArrayOf(1, 9, 5, 3)).contains("REFUSED (status 5, error at byte 3)"))
        assertEquals("not a receipt", describeReceipt(byteArrayOf(1)))
    }
}
