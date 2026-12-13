package com.beatvault.engine.export

/**
 * Client-side merge (design §10.3.1): what the USB holds now + the user's
 * choices → the complete content to ask the export-builder for.
 * Exports are cumulative: a playlist only leaves the stick when removed explicitly.
 */
object UsbMerger {

    enum class Action { Keep, Update, Remove }

    /** A playlist as the server has it now. */
    data class ServerPlaylist(val id: String, val name: String, val hashes: List<String>)

    data class Owner(val server: String, val userId: String)

    data class Input(
        val owner: Owner,
        /** `null` for a stick with no BeatVault content yet. */
        val current: UsbState?,
        /** Action per playlist already on the stick, keyed by its name there. Missing = Keep. */
        val actions: Map<String, Action> = emptyMap(),
        /** Server playlists to add, in the order the user picked them. */
        val additions: List<ServerPlaylist> = emptyList(),
        /** Current server content of the stick's playlists, by source id (needed for Update and diffs). */
        val serverPlaylists: Map<String, ServerPlaylist> = emptyMap(),
    )

    enum class ChangeKind { Added, Updated, Kept, Removed }

    data class PlaylistChange(
        val name: String,
        val kind: ChangeKind,
        /** Tracks gained / lost on the stick by this export. */
        val added: Int = 0,
        val removed: Int = 0,
        /** For Kept: how the server copy differs from the stick (`null` = unknown or same). */
        val serverDelta: Delta? = null,
        /**
         * For Added: its name on the server, if it clashed and became "Warm Up (2)".
         * For Updated: its previous name on the stick.
         */
        val renamedFrom: String? = null,
    )

    data class Delta(val added: Int, val removed: Int)

    data class ExportPlaylist(val name: String, val hashes: List<String>, val sourceId: String?)

    /** Body of `POST /exports` (explicit form) plus what the UI shows. */
    data class Result(
        val playlists: List<ExportPlaylist>,
        val trackIds: Map<String, Int>,
        val changes: List<PlaylistChange>,
        val warnings: List<Warning>,
    )

    sealed interface Warning {
        /** "Update" chosen but the playlist no longer exists on the server: kept as is. */
        data class UpdateUnavailable(val name: String) : Warning
    }

    sealed interface Error {
        /** The stick holds another user's or server's library (design §10.3). */
        data class ForeignOwner(val server: String, val userId: String) : Error
        data object NothingToExport : Error
    }

    sealed interface Outcome {
        data class Ok(val result: Result) : Outcome
        data class Failed(val error: Error) : Outcome
    }

    fun merge(input: Input): Outcome {
        val current = input.current
        if (current != null && (current.server != input.owner.server || current.userId != input.owner.userId)) {
            return Outcome.Failed(Error.ForeignOwner(current.server, current.userId))
        }

        val out = mutableListOf<ExportPlaylist>()
        val changes = mutableListOf<PlaylistChange>()
        val warnings = mutableListOf<Warning>()
        val additionsById = input.additions.associateBy { it.id }
        val handledSources = mutableSetOf<String>()

        for (pl in current?.playlists.orEmpty()) {
            val onServer = pl.sourceId?.let { input.serverPlaylists[it] ?: additionsById[it] }
            // Re-adding a playlist that is already on the stick means "update it".
            val requested = if (pl.sourceId != null && pl.sourceId in additionsById) Action.Update
            else input.actions[pl.name] ?: Action.Keep
            pl.sourceId?.let { handledSources += it }

            when (requested) {
                Action.Remove -> changes += PlaylistChange(pl.name, ChangeKind.Removed, removed = pl.hashes.distinct().size)
                Action.Update -> if (onServer == null) {
                    warnings += Warning.UpdateUnavailable(pl.name)
                    out += ExportPlaylist(pl.name, pl.hashes.distinct(), pl.sourceId)
                    changes += PlaylistChange(pl.name, ChangeKind.Kept)
                } else {
                    val next = onServer.hashes.distinct()
                    val d = delta(pl.hashes, next)
                    val others = current?.playlists.orEmpty().filter { it !== pl && input.actions[it.name] != Action.Remove }.map { it.name }
                    val name = uniqueName(onServer.name, (others + out.map { it.name }).toSet())
                    out += ExportPlaylist(name, next, pl.sourceId)
                    changes += PlaylistChange(
                        name, ChangeKind.Updated, added = d.added, removed = d.removed,
                        renamedFrom = pl.name.takeIf { it != name },
                    )
                }
                Action.Keep -> {
                    out += ExportPlaylist(pl.name, pl.hashes.distinct(), pl.sourceId)
                    val d = onServer?.let { delta(pl.hashes, it.hashes) }?.takeIf { it.added + it.removed > 0 }
                    changes += PlaylistChange(pl.name, ChangeKind.Kept, serverDelta = d)
                }
            }
        }

        for (add in input.additions) {
            if (add.id in handledSources) continue
            handledSources += add.id
            val name = uniqueName(add.name, out.map { it.name }.toSet())
            val hashes = add.hashes.distinct()
            out += ExportPlaylist(name, hashes, add.id)
            changes += PlaylistChange(
                name, ChangeKind.Added, added = hashes.size,
                renamedFrom = add.name.takeIf { it != name },
            )
        }

        if (out.isEmpty() || out.all { it.hashes.isEmpty() }) return Outcome.Failed(Error.NothingToExport)

        return Outcome.Ok(Result(out, assignIds(current, out), changes, warnings))
    }

    /**
     * Tracks already on the stick keep their id (their ANLZ paths must not move,
     * design §10.2.1); new ones get max+1… in hash order. Ids of tracks that left
     * are never reused, so a stale ANLZ file can't be mistaken for a fresh one.
     */
    private fun assignIds(current: UsbState?, playlists: List<ExportPlaylist>): Map<String, Int> {
        val existing = current?.tracks.orEmpty()
        var next = (existing.values.maxOfOrNull { it.id } ?: 0) + 1
        val needed = playlists.flatMap { it.hashes }.toSortedSet()
        val ids = LinkedHashMap<String, Int>()
        for (hash in needed) existing[hash]?.let { ids[hash] = it.id }
        for (hash in needed) if (hash !in ids) ids[hash] = next++
        return ids
    }

    fun delta(from: List<String>, to: List<String>): Delta {
        val a = from.toSet()
        val b = to.toSet()
        return Delta(added = (b - a).size, removed = (a - b).size)
    }

    fun uniqueName(name: String, taken: Set<String>): String {
        if (name !in taken) return name
        var n = 2
        while ("$name ($n)" in taken) n++
        return "$name ($n)"
    }
}
