package com.beatvault.core.marks

import org.junit.Assert.assertEquals
import org.junit.Test

/** Milestone M20. */
class MarksTest {
    @Test
    fun barsAreCountedAsInRekordbox() {
        // Read off its screen: two songs, each at some moment.
        assertEquals(183L to 1, Grid(126.0, 228.0).place(347_200.0))
        assertEquals(186L to 2, Grid(145.0, 60.0).place(306_800.0))
        // Whichever downbeat the grid was placed on, the first whole bar is the 1.
        val grid = Grid(120.0, 60_300.0)
        assertEquals(1L to 1, grid.place(300.0))
        assertEquals(0L to 4, grid.place(297.0))
        assertEquals(2L to 2, grid.place(2_800.0))
        assertEquals(1L to 1, Grid(120.0, 0.0).place(0.0))
    }

    @Test
    fun snapsToTheNearestBeatOfTheTrack() {
        val grid = Grid(120.0, 10_200.0)
        assertEquals(700.0, grid.nearestBeatMs(930.0), 1e-9)
        assertEquals(1_200.0, grid.nearestBeatMs(970.0), 1e-9)
        assertEquals(200.0, Grid(120.0, 200.0).nearestBeatMs(0.0), 1e-9)
        assertEquals("not before the start", 400.0, Grid(120.0, 400.0).nearestBeatMs(0.0), 1e-9)
    }

    @Test
    fun eachPhonesChangesSurviveTheOthers() {
        fun cue(slot: Int, at: Int) = Cue(slot, at.toDouble())
        val base = Marks(Grid(120.0, 0.0), listOf(cue(1, 10), cue(2, 20), cue(3, 30)))
        val mine = base.with(cue(1, 11)).without(2)
        val theirs = base.with(cue(1, 12)).with(cue(4, 40)).without(3).copy(grid = Grid(121.0, 0.0))
        assertEquals(Marks(Grid(121.0, 0.0), listOf(cue(1, 11), cue(4, 40))), merge(base, mine, theirs))
    }
}
