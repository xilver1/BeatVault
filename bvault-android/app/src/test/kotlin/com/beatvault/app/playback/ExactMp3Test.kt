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
    fun onlyWhatMisleadsIsTaken() {
        val frame = frame("Xing", 0xF)
        removeMisleading(frame, 0, frame.size)
        val left = ByteBuffer.wrap(frame, 40, 360)
        assertEquals(listOf(0xB, 1234, 5678, 99), List(4) { left.int })
        assertEquals("Lavc", String(frame, 56, 4))

        // Constant bit rate: only how many frames there are.
        val constant = frame("Info", 0xF)
        removeMisleading(constant, 0, constant.size)
        assertEquals(listOf(0xE, 5678, 0x00010203), ByteBuffer.wrap(constant, 40, 360).let { b -> List(3) { b.int } })

        for (other in listOf(frame("Info", 6), frame("Xing", 3), ByteArray(20))) {
            val before = other.clone()
            removeMisleading(other, 0, other.size)
            assertArrayEquals(before, other)
        }
    }
}
