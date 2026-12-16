package com.beatvault.engine.export

/**
 * Decides, file by file, what a transfer must do to turn the stick into the
 * manifest (technical design §10.5). Pure: the caller supplies the listing and
 * a [FileVerifier] that reads content only when a decision needs it.
 */
object ExportPlanner {

    /** One file as listed on the stick (SAF `COLUMN_SIZE` / `COLUMN_LAST_MODIFIED`). */
    data class UsbFile(val size: Long, val lastModifiedMillis: Long? = null)

    /** Reads content from the stick when size alone cannot decide. `null` = unreadable. */
    interface FileVerifier {
        /** Track identity of an audio file (first MiB + length). */
        fun sampleHash(path: String): String?

        /** xxh3 of the whole file, for rendered files. */
        fun fullHash(path: String): String?
    }

    data class Options(
        /** Re-check audio by hash even when the size matches (reads 1 MiB per track). */
        val deepVerifyAudio: Boolean = false,
        /** Delete audio/ANLZ that nothing references any more. */
        val removeOrphans: Boolean = false,
        /** Replace analyses a player has changed since the last export, e.g. by saving a cue. */
        val overwriteChangedOutside: Boolean = false,
    )

    enum class Kind { Add, Rewrite, Skip, Delete }

    enum class Reason {
        Missing, SizeDiffers, ContentDiffers, NoServerHash, Unreadable,
        SameName, VerifiedHash, RecordedInState, ChangedOutside,
        LeftoverTemp, Orphan, Obsolete,
    }

    data class Step(
        val path: String,
        val kind: Kind,
        val reason: Reason,
        /** Bytes to write (Add/Rewrite) or bytes freed (Delete). */
        val bytes: Long,
        val entry: ManifestEntry? = null,
    )

    data class Plan(
        /** In execution order (design §10.6): temp cleanup, audio, ANLZ, other rendered files, `export.pdb`, orphans. */
        val steps: List<Step>,
        val bytesToWrite: Long,
        /** Free space needed while transferring (orphans are deleted only at the end). */
        val bytesRequired: Long,
        val freeBytes: Long,
        val orphans: List<String>,
        val orphanBytes: Long,
        /** Analyses somebody else has changed since the last export, kept or not. */
        val changedOutside: List<String>,
    ) {
        val fits: Boolean get() = bytesRequired <= freeBytes
        val freeAfter: Long
            get() = freeBytes - bytesRequired + steps.filter { it.kind == Kind.Delete && it.reason == Reason.Orphan }.sumOf { it.bytes }
        fun of(kind: Kind): List<Step> = steps.filter { it.kind == kind }
    }

    fun plan(
        manifest: Manifest,
        listing: Map<String, UsbFile>,
        state: UsbState?,
        freeBytes: Long,
        verifier: FileVerifier,
        options: Options = Options(),
    ): Plan {
        val changedOutside = mutableListOf<String>()
        val decided = manifest.entries.map { e ->
            // A leftover means that replacing this file was already decided, and cut short.
            val interrupted = e.usbPath + UsbLayout.TMP_SUFFIX in listing
            val step = decide(e, listing[e.usbPath], state, verifier, options)
            val record = state?.files?.get(e.usbPath)
            if (interrupted || !changedOutside(step, listing[e.usbPath], record, verifier)) return@map step
            changedOutside += e.usbPath
            if (options.overwriteChangedOutside) step else step.copy(kind = Kind.Skip, reason = Reason.ChangedOutside, bytes = 0)
        }

        val wanted = manifest.entries.mapTo(HashSet()) { it.usbPath }
        val temps = listing.filterKeys { it.endsWith(UsbLayout.TMP_SUFFIX) }
            .map { (path, f) -> Step(path, Kind.Delete, Reason.LeftoverTemp, f.size) }
        // Another program's names can look like ours: rekordbox's analyses do.
        val kept = state?.kept.orEmpty().flatMapTo(HashSet()) { it.analysisFiles + it.path }
        val orphanFiles = listing.filter { (path, _) ->
            path !in wanted && path !in kept && !path.endsWith(UsbLayout.TMP_SUFFIX) && UsbLayout.isManagedForCleanup(path)
        }
        val orphanSteps = if (options.removeOrphans) {
            orphanFiles.map { (path, f) -> Step(path, Kind.Delete, Reason.Orphan, f.size) }.sortedBy { it.path }
        } else emptyList()

        // Named after the content, so each export leaves the previous one behind.
        val obsolete = state?.files.orEmpty().keys
            .filter { it.startsWith(UsbLayout.DEVICE_LIBRARY_BACKUP) && it !in wanted && it in listing }
            .map { Step(it, Kind.Delete, Reason.Obsolete, listing.getValue(it).size) }

        val writes = decided.filter { it.kind == Kind.Add || it.kind == Kind.Rewrite }
        val bytesToWrite = writes.sumOf { it.bytes }
        // New bytes land in a temp file before the old one is removed, so a rewrite
        // only nets its growth — but needs room for the largest single temp copy.
        val growth = writes.sumOf { s ->
            val old = if (s.kind == Kind.Rewrite) listing[s.path]?.size ?: 0 else 0
            s.bytes - old
        }
        val headroom = writes.filter { it.kind == Kind.Rewrite }.maxOfOrNull { listing[it.path]?.size ?: 0 } ?: 0
        val freedByTemps = temps.sumOf { it.bytes }
        val required = maxOf(0, growth + headroom - freedByTemps)

        return Plan(
            steps = temps + decided.sortedWith(compareBy({ writeRank(it.path) }, { it.path })) + obsolete + orphanSteps,
            bytesToWrite = bytesToWrite,
            bytesRequired = required,
            freeBytes = freeBytes,
            orphans = orphanFiles.keys.sorted(),
            orphanBytes = orphanFiles.values.sumOf { it.size },
            changedOutside = changedOutside,
        )
    }

    private fun decide(
        e: ManifestEntry,
        onUsb: UsbFile?,
        state: UsbState?,
        verifier: FileVerifier,
        options: Options,
    ): Step {
        fun step(kind: Kind, reason: Reason) =
            Step(e.usbPath, kind, reason, if (kind == Kind.Skip) 0 else e.size, e)

        if (onUsb == null) return step(Kind.Add, Reason.Missing)
        if (onUsb.size != e.size) return step(Kind.Rewrite, Reason.SizeDiffers)

        return when (val source = e.source) {
            is Source.Raw -> if (!options.deepVerifyAudio) {
                step(Kind.Skip, Reason.SameName) // the file name is the content hash
            } else when (verifier.sampleHash(e.usbPath)) {
                null -> step(Kind.Rewrite, Reason.Unreadable)
                source.hash -> step(Kind.Skip, Reason.VerifiedHash)
                else -> step(Kind.Rewrite, Reason.ContentDiffers)
            }

            // Never trust size alone for rendered files: PDB pages are 4096-byte
            // aligned, so a changed database often keeps its size (design §19.1).
            is Source.Staging -> {
                val expected = source.hash ?: return step(Kind.Rewrite, Reason.NoServerHash)
                if (recordedUnchanged(e, expected, onUsb, state)) return step(Kind.Skip, Reason.RecordedInState)
                when (verifier.fullHash(e.usbPath)) {
                    null -> step(Kind.Rewrite, Reason.Unreadable)
                    expected -> step(Kind.Skip, Reason.VerifiedHash)
                    else -> step(Kind.Rewrite, Reason.ContentDiffers)
                }
            }
        }
    }

    /** Whether [step] would replace an analysis that is no longer the one we wrote. */
    private fun changedOutside(step: Step, onUsb: UsbFile?, record: FileRecord?, verifier: FileVerifier): Boolean {
        if (step.kind != Kind.Rewrite || step.reason == Reason.Unreadable || !step.path.startsWith(UsbLayout.ANLZ)) return false
        if (onUsb == null || record?.hash == null) return false
        return onUsb.size != record.size || verifier.fullHash(step.path).let { it != null && it != record.hash }
    }

    /** state.json says we wrote exactly this file and it has not been touched since. */
    private fun recordedUnchanged(e: ManifestEntry, expected: String, onUsb: UsbFile, state: UsbState?): Boolean {
        val record = state?.files?.get(e.usbPath) ?: return false
        if (record.size != e.size || record.hash != expected) return false
        // The same time, not an earlier one: a player's clock may well be wrong.
        return record.modified != null && record.modified == onUsb.lastModifiedMillis
    }

    /** Write order: audio first, the PDB last — it is the commit point the CDJ reads. */
    private fun writeRank(path: String): Int = when {
        path.startsWith(UsbLayout.CONTENTS) -> 0
        path.startsWith(UsbLayout.ANLZ) -> 1
        path == UsbLayout.EXPORT_PDB -> 3
        else -> 2
    }
}
