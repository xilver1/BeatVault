package com.beatvault.engine.export

import com.beatvault.engine.export.UsbMerger.Action
import com.beatvault.engine.export.UsbMerger.ChangeKind
import com.beatvault.engine.export.UsbMerger.Input
import com.beatvault.engine.export.UsbMerger.ServerPlaylist
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Milestone M6 — merge rules of technical design §10.3.1. */
class UsbMergerTest {

    private val a = UsbPlaylist("pa", "A", listOf(h(1), h(2)))
    private val serverA = ServerPlaylist("pa", "A", listOf(h(1), h(2)))
    private val serverB = ServerPlaylist("pb", "B", listOf(h(2), h(3)))

    private fun ok(input: Input): UsbMerger.Result =
        (UsbMerger.merge(input) as? UsbMerger.Outcome.Ok)?.result ?: throw AssertionError(UsbMerger.merge(input).toString())

    private fun UsbMerger.Result.names() = playlists.map { it.name }
    private fun UsbMerger.Result.hashesOf(name: String) = playlists.single { it.name == name }.hashes
    private fun UsbMerger.Result.change(name: String) = changes.single { it.name == name }

    @Test
    fun firstExportToEmptyStick() {
        val r = ok(Input(OWNER, current = null, additions = listOf(serverA)))
        assertEquals(listOf("A"), r.names())
        assertEquals(mapOf(h(1) to 1, h(2) to 2), r.trackIds)
        assertEquals(ChangeKind.Added, r.change("A").kind)
        assertEquals(2, r.change("A").added)
    }

    @Test
    fun addingBKeepsA() {
        val r = ok(Input(OWNER, state(listOf(a)), additions = listOf(serverB)))
        assertEquals(listOf("A", "B"), r.names())
        assertEquals(listOf(h(1), h(2)), r.hashesOf("A"))
        assertEquals(ChangeKind.Kept, r.change("A").kind)
        assertEquals(ChangeKind.Added, r.change("B").kind)
    }

    @Test
    fun updateTakesServerContent() {
        val grown = ServerPlaylist("pa", "A", listOf(h(2), h(4), h(5)))
        val r = ok(Input(OWNER, state(listOf(a)), actions = mapOf("A" to Action.Update), serverPlaylists = mapOf("pa" to grown)))
        assertEquals(listOf(h(2), h(4), h(5)), r.hashesOf("A"))
        val c = r.change("A")
        assertEquals(ChangeKind.Updated, c.kind)
        assertEquals(2, c.added)
        assertEquals(1, c.removed)
    }

    @Test
    fun updateTakesTheNewNameUnlessAnotherHasIt() {
        val b = UsbPlaylist("pb", "B", serverB.hashes)
        fun renamedTo(name: String, removeB: Boolean = false) = ok(
            Input(
                OWNER, state(listOf(a, b)),
                actions = mapOf("A" to Action.Update) + if (removeB) mapOf("B" to Action.Remove) else emptyMap(),
                serverPlaylists = mapOf("pa" to serverA.copy(name = name)),
            ),
        )
        assertEquals(listOf("C", "B"), renamedTo("C").names())
        assertEquals("A", renamedTo("C").change("C").renamedFrom)
        assertEquals(listOf("B (2)", "B"), renamedTo("B").names())
        assertEquals("the other one is leaving", listOf("B"), renamedTo("B", removeB = true).names())
        assertNull(renamedTo("A").change("A").renamedFrom)
    }

    @Test
    fun keptPlaylistIgnoresServerChangesButReportsThem() {
        val grown = ServerPlaylist("pa", "A", listOf(h(1), h(2), h(9)))
        val r = ok(Input(OWNER, state(listOf(a)), serverPlaylists = mapOf("pa" to grown)))
        assertEquals(listOf(h(1), h(2)), r.hashesOf("A"))
        assertEquals(UsbMerger.Delta(added = 1, removed = 0), r.change("A").serverDelta)
    }

    @Test
    fun keptAndUnchangedHasNoDelta() {
        val r = ok(Input(OWNER, state(listOf(a)), serverPlaylists = mapOf("pa" to serverA), additions = listOf(serverB)))
        assertNull(r.change("A").serverDelta)
    }

    @Test
    fun removeDropsOnlyThatPlaylist() {
        val b = UsbPlaylist("pb", "B", serverB.hashes)
        val r = ok(Input(OWNER, state(listOf(a, b)), actions = mapOf("A" to Action.Remove)))
        assertEquals(listOf("B"), r.names())
        assertEquals(ChangeKind.Removed, r.change("A").kind)
        assertEquals(setOf(h(2), h(3)), r.trackIds.keys)
    }

    @Test
    fun removingEverythingIsRejected() {
        val result = UsbMerger.merge(Input(OWNER, state(listOf(a)), actions = mapOf("A" to Action.Remove)))
        assertEquals(UsbMerger.Outcome.Failed(UsbMerger.Error.NothingToExport), result)
    }

    @Test
    fun existingIdsArePreservedAndNewOnesAppendInHashOrder() {
        // On the stick: h(1)=7, h(2)=3 (ids need not be dense). Max ever = 7.
        val current = state(listOf(a), tracks = mapOf(h(1) to 7, h(2) to 3))
        val r = ok(Input(OWNER, current, additions = listOf(ServerPlaylist("pc", "C", listOf(h(6), h(5))))))
        assertEquals(7, r.trackIds[h(1)])
        assertEquals(3, r.trackIds[h(2)])
        assertEquals(8, r.trackIds[h(5)])
        assertEquals(9, r.trackIds[h(6)])
    }

    @Test
    fun idsOfRemovedTracksAreNeverReused() {
        // h(9) had the highest id but leaves with A; a new track must not take 9.
        val current = state(listOf(UsbPlaylist("pa", "A", listOf(h(9))), UsbPlaylist("pb", "B", listOf(h(2)))),
            tracks = mapOf(h(2) to 1, h(9) to 9))
        val r = ok(Input(OWNER, current, actions = mapOf("A" to Action.Remove),
            additions = listOf(ServerPlaylist("pc", "C", listOf(h(4))))))
        assertEquals(10, r.trackIds[h(4)])
        assertEquals(1, r.trackIds[h(2)])
    }

    @Test
    fun duplicateNameGetsSuffix() {
        val otherA = ServerPlaylist("other", "A", listOf(h(7)))
        val r = ok(Input(OWNER, state(listOf(a)), additions = listOf(otherA)))
        assertEquals(listOf("A", "A (2)"), r.names())
        assertEquals("A", r.change("A (2)").renamedFrom)
    }

    @Test
    fun readdingAPlaylistAlreadyOnTheStickUpdatesItInsteadOfDuplicating() {
        val grown = ServerPlaylist("pa", "A", listOf(h(1), h(2), h(3)))
        val r = ok(Input(OWNER, state(listOf(a)), additions = listOf(grown)))
        assertEquals(listOf("A"), r.names())
        assertEquals(ChangeKind.Updated, r.change("A").kind)
        assertEquals(1, r.change("A").added)
    }

    @Test
    fun updateOfDeletedServerPlaylistKeepsSnapshotWithWarning() {
        val r = ok(Input(OWNER, state(listOf(a)), actions = mapOf("A" to Action.Update)))
        assertEquals(listOf(h(1), h(2)), r.hashesOf("A"))
        assertEquals(listOf(UsbMerger.Warning.UpdateUnavailable("A")), r.warnings)
    }

    @Test
    fun duplicateHashesInsideAPlaylistAreCollapsed() {
        val r = ok(Input(OWNER, null, additions = listOf(ServerPlaylist("px", "X", listOf(h(1), h(2), h(1))))))
        assertEquals(listOf(h(1), h(2)), r.hashesOf("X"))
    }

    @Test
    fun foreignStickIsRefused() {
        val foreign = state(listOf(a), userId = "someone-else")
        assertEquals(
            UsbMerger.Outcome.Failed(UsbMerger.Error.ForeignOwner(SERVER, "someone-else")),
            UsbMerger.merge(Input(OWNER, foreign, additions = listOf(serverB))),
        )
        val otherServer = state(listOf(a), server = "https://other.example")
        assert(UsbMerger.merge(Input(OWNER, otherServer)) is UsbMerger.Outcome.Failed)
    }
}
