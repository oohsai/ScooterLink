package dev.hnesslink

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ButtonsAndFacesTest {
    @Test fun decoderCollapsesAutoRepeat() {
        val d = PressDecoder(repeatWindowMs = 450)
        assertEquals(PressEvent.Press(2), d.onRaw(2, 0))
        assertEquals(PressEvent.Repeat(2), d.onRaw(2, 300))
        assertEquals(PressEvent.Repeat(2), d.onRaw(2, 600))
        assertEquals(PressEvent.Press(2), d.onRaw(2, 2000))
        assertEquals(PressEvent.Press(1), d.onRaw(1, 2100))
    }

    @Test fun mapLearnReplacesOldCodesAndRoundTrips() {
        val learned = ButtonMap.DEFAULT.learn(0x0B, Button.UP)
        assertEquals(Button.UP, learned.lookup(0x0B))
        assertEquals(null, learned.lookup(5))
        assertEquals(Button.NEXT, learned.lookup(2))
        assertEquals(learned, ButtonMap.parse(learned.serialize()))
        assertEquals(ButtonMap.DEFAULT, ButtonMap.parse("garbage"))
        assertEquals(ButtonMap.DEFAULT, ButtonMap.parse(null))
    }

    @Test fun nextAndPreviousActImmediately() {
        val e = FaceEngine()
        assertEquals(listOf(Command.Next), e.onPress(Button.NEXT, 0))
        assertEquals(listOf(Command.Previous), e.onPress(Button.PREVIOUS, 10))
        assertEquals(listOf(Command.PlayPause), e.onPress(Button.SELECT, 20))
        assertEquals(emptyList<Command>(), e.onPress(null, 30))
    }

    @Test fun singleUpWaitsThenFires() {
        val e = FaceEngine(comboWindowMs = 350)
        assertEquals(emptyList<Command>(), e.onPress(Button.UP, 1000))
        assertEquals(emptyList<Command>(), e.onTick(1200))
        assertEquals(listOf(Command.VolumeUp), e.onTick(1360))
        assertEquals(emptyList<Command>(), e.onTick(2000))
    }

    @Test fun upThenDownWithinWindowSwitchesFaceOnly() {
        val e = FaceEngine(comboWindowMs = 350)
        e.onPress(Button.UP, 1000)
        assertEquals(listOf(Command.NextFace), e.onPress(Button.DOWN, 1200))
        assertEquals(emptyList<Command>(), e.onTick(2000))
    }

    @Test fun upThenDownAfterWindowIsTwoVolumeSteps() {
        val e = FaceEngine(comboWindowMs = 350)
        e.onPress(Button.UP, 1000)
        val second = e.onPress(Button.DOWN, 1500)
        assertEquals(listOf(Command.VolumeUp), second)
        assertEquals(listOf(Command.VolumeDown), e.onTick(1900))
    }

    @Test fun nextWhileUpIsPendingFlushesUpFirst() {
        val e = FaceEngine()
        e.onPress(Button.UP, 1000)
        assertEquals(listOf(Command.VolumeUp, Command.Next), e.onPress(Button.NEXT, 1100))
    }

    @Test fun heldVolumeRepeatsButHeldNextDoesNot() {
        val e = FaceEngine()
        e.onPress(Button.DOWN, 0)
        assertEquals(listOf(Command.VolumeDown, Command.VolumeDown), e.onRepeat(Button.DOWN, 300))
        assertEquals(listOf(Command.VolumeDown), e.onRepeat(Button.DOWN, 600))
        assertEquals(emptyList<Command>(), e.onRepeat(Button.NEXT, 900))
    }

    @Test fun facesCycle() {
        var f = Face.NAVIGATION
        val seen = mutableListOf(f)
        repeat(Face.entries.size) { f = f.next(); seen += f }
        assertEquals(Face.NAVIGATION, seen.last())
        assertTrue(seen.toSet().size == Face.entries.size)
    }
}
