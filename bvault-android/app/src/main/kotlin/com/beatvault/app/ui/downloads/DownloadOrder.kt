package com.beatvault.app.ui.downloads

import com.beatvault.core.downloads.Download
import com.beatvault.core.downloads.DownloadSource
import com.beatvault.core.downloads.DownloadStage
import java.time.LocalDate
import java.time.ZoneId

enum class DownloadOrder { Day, Source, Size, Stage }

/** What the downloads under one heading have in common. */
sealed interface DownloadGroup {
    data object Active : DownloadGroup
    data class Day(val date: LocalDate) : DownloadGroup
    data class From(val source: DownloadSource) : DownloadGroup
    data object Failed : DownloadGroup
    data object NotAnalyzed : DownloadGroup
    data object Analyzed : DownloadGroup

    /** In order of size there is nothing to tell apart. */
    data object All : DownloadGroup
}

/** The downloads under the headings that [order] gives, both in the order they are shown. */
fun arrange(downloads: List<Download>, order: DownloadOrder, zone: ZoneId = ZoneId.systemDefault()): Map<DownloadGroup, List<Download>> {
    val newestFirst = downloads.sortedByDescending { it.date }
    return when (order) {
        // What is on its way comes before any day.
        DownloadOrder.Day -> newestFirst.sortedByDescending { it.stage.isActive }
            .groupBy { if (it.stage.isActive) DownloadGroup.Active else DownloadGroup.Day(it.date.atZone(zone).toLocalDate()) }
        DownloadOrder.Source -> newestFirst.sortedBy { it.source }.groupBy { DownloadGroup.From(it.source) }
        // Nothing is known of the size until it is here.
        DownloadOrder.Size -> newestFirst.sortedByDescending { it.track?.sizeBytes ?: -1 }.groupBy { DownloadGroup.All }
        DownloadOrder.Stage -> newestFirst.groupBy { it.stage.group() }.toSortedMap(compareBy { STAGES.indexOf(it) })
    }
}

private val STAGES = listOf(DownloadGroup.Active, DownloadGroup.Failed, DownloadGroup.NotAnalyzed, DownloadGroup.Analyzed)

private fun DownloadStage.group(): DownloadGroup = when (this) {
    DownloadStage.Queued, DownloadStage.Downloading, DownloadStage.Waiting -> DownloadGroup.Active
    DownloadStage.Failed -> DownloadGroup.Failed
    DownloadStage.Analyzing, DownloadStage.AnalysisFailed -> DownloadGroup.NotAnalyzed
    DownloadStage.Ready -> DownloadGroup.Analyzed
}
