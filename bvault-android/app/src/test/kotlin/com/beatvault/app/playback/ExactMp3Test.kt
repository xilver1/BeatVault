package com.beatvault.app.playback

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.ByteBuffer

/** Milestone M20: the time after a jump is the real one. */
class ExactMp3Test {
    private fun frame(tag: String, flags: Int) = ByteBuffer.allocate(400).apply {
        position(36)
        put(tag.toByteArray()).putInt(flags).putInt(1234).putInt(5678)
        repeat(100) { put(it.toByte()) }
        putInt(99) // the quality
        put("Lavc".toByteArray())
    }.array()

    @Test
    fun onlyTheTableIsTaken() {
        val frame = frame("Xing", 0xF)
        removeTable(frame, 0, frame.size)
        val left = ByteBuffer.wrap(frame, 40, 360)
        assertEquals(listOf(0xB, 1234, 5678, 99), List(4) { left.int })
        assertEquals("Lavc", String(frame, 56, 4))

        // Constant bit rate: exact already.
        for (other in listOf(frame("Info", 0xF), frame("Xing", 3), ByteArray(20))) {
            val before = other.clone()
            removeTable(other, 0, other.size)
            assertArrayEquals(before, other)
        }
    }
}
