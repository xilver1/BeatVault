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
    )

    enum class Kind { Add, Rewrite, Skip, Delete }

    enum class Reason {
        Missing, SizeDiffers, ContentDiffers, NoServerHash, Unreadable,
        SameName, VerifiedHash, RecordedInState,
        LeftoverTemp, Orphan,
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
        val decided = manifest.entries.map { decide(it, listing[it.usbPath], state, verifier, options) }

        val wanted = manifest.entries.mapTo(HashSet()) { it.usbPath }
        val temps = listing.filterKeys { it.endsWith(UsbLayout.TMP_SUFFIX) }
            .map { (path, f) -> Step(path, Kind.Delete, Reason.LeftoverTemp, f.size) }
        val orphanFiles = listing.filter { (path, _) ->
            path !in wanted && !path.endsWith(UsbLayout.TMP_SUFFIX) && UsbLayout.isManagedForCleanup(path)
        }
        val orphanSteps = if (options.removeOrphans) {
            orphanFiles.map { (path, f) -> Step(path, Kind.Delete, Reason.Orphan, f.size) }.sortedBy { it.path }
        } else emptyList()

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
            steps = temps + decided.sortedWith(compareBy({ writeRank(it.path) }, { it.path })) + orphanSteps,
            bytesToWrite = bytesToWrite,
            bytesRequired = required,
            freeBytes = freeBytes,
            orphans = orphanFiles.keys.sorted(),
            orphanBytes = orphanFiles.values.sumOf { it.size },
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

    /** state.json says we wrote exactly this file and it has not been touched since. */
    private fun recordedUnchanged(e: ManifestEntry, expected: String, onUsb: UsbFile, state: UsbState?): Boolean {
        val record = state?.files?.get(e.usbPath) ?: return false
        if (record.size != e.size || record.hash != expected) return false
        val modified = onUsb.lastModifiedMillis ?: return false
        val exportedAt = runCatching { java.time.Instant.parse(state.exportedAt).toEpochMilli() }.getOrNull()
            ?: return false
        // FAT timestamps have 2 s resolution.
        return modified <= exportedAt + 2_000
    }

    /** Write order: audio first, the PDB last — it is the commit point the CDJ reads. */
    private fun writeRank(path: String): Int = when {
        path.startsWith(UsbLayout.CONTENTS) -> 0
        path.startsWith(UsbLayout.ANLZ) -> 1
        path == UsbLayout.EXPORT_PDB -> 3
        else -> 2
    }
}
