package dev.hnesslink

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AssignmentsTest {
    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    @Test fun matchesTheIosByteLayout() {
        val a = Assignments.all(includeColors = true)
        assertEquals(27, a.size)
        assertArrayEquals(bytes(1, 1, 0, 5, 1, 7, 0x80, 0), a[0])
        assertArrayEquals(bytes(1, 2, 0, 6, 1, 7, 0x81, 0), a[1])
        assertArrayEquals(bytes(1, 3, 0, 1, 2), a[2])
        assertArrayEquals(bytes(2, 11, 0, 2, 0xD6, 0x47, 0x47), a[10])
    }

    @Test fun withoutColoursOnlyTheTenFunctionsRemain() {
        assertEquals(10, Assignments.all(includeColors = false).size)
    }

    @Test fun resultParsing() {
        assertEquals("OK", Assignments.describeResult(bytes(1, 1, 0, 1)))
        assertEquals("already registered (OK)", Assignments.describeResult(bytes(1, 1, 0, 13)))
        assertTrue(Assignments.describeResult(bytes(1, 1, 0, 12, 5)).contains("at 5"))
        assertFalse(Assignments.isFailure(bytes(1, 1, 0, 13)))
        assertTrue(Assignments.isFailure(bytes(1, 1, 0, 11)))
        assertTrue(Assignments.isFailure(bytes(1)))
    }

    @Test fun serviceUuidsMatchTheProtocolDoc() {
        assertEquals("592c1017-9c7b-4a35-aba6-f268592fb8fc", Sab.Security.service.toString())
        assertEquals("6c060578-d1d9-460a-b86f-eb97f01b2227", Sab.Data.buttons.toString())
        assertEquals("00002a19-0000-1000-8000-00805f9b34fb", Sab.BATTERY_LEVEL.toString())
    }
}
