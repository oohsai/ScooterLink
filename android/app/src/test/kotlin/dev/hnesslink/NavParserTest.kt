package dev.hnesslink

import org.junit.Assert.assertEquals
import org.junit.Test

class NavParserTest {
    @Test fun distanceInTitleInstructionInText() {
        val n = NavParser.parse(listOf("200 m", "Turn left onto Main Street", "12 min · 5.2 km · 14:32", null))
        assertEquals("200 m", n.distance)
        assertEquals("Turn left onto Main Street", n.instruction)
        assertEquals("14:32", n.eta)
        assertEquals("12 min · 5.2 km", n.remaining)
    }

    @Test fun instructionInTitleDistanceInText() {
        val n = NavParser.parse(listOf("Turn right onto MG Road", "In 450 m", "8 min • 3.1 km • 09:15 AM", null))
        assertEquals("450 m", n.distance)
        assertEquals("Turn right onto MG Road", n.instruction)
        assertEquals("09:15 AM", n.eta)
    }

    @Test fun distanceInsideTheInstruction() {
        val n = NavParser.parse(listOf("Turn left in 300 m", null, null, null))
        assertEquals("300 m", n.distance)
        assertEquals("Turn left", n.instruction)
    }

    @Test fun kilometreDistancesWithDecimalComma() {
        val n = NavParser.parse(listOf("Head north", "1,2 km", null, null))
        assertEquals("1,2 km", n.distance)
        assertEquals("Head north", n.instruction)
    }

    @Test fun nothingUsefulGivesEmptyFields() {
        val n = NavParser.parse(listOf(null, null, null, null))
        assertEquals(NavText(null, null, null, null), n)
    }
}
