package com.beatvault.app.ui.downloads

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.beatvault.app.R
import com.beatvault.app.ui.components.BvStatusChip
import com.beatvault.app.ui.theme.BvTheme
import com.beatvault.core.downloads.Download
import java.time.Duration
import java.time.Instant

object WaitingTags {
    const val LIST = "waiting.list"
    const val FROM_YOUTUBE = "waiting.from_youtube"
    const val CANCEL = "waiting.cancel"
}

/** How long a file nobody sends is asked for: as soulseek-ingest does. */
private val WAITS = Duration.ofDays(7)

/** Soulseek files whose owners aren't connected, asked for again now and then. */
@Composable
fun Waiting(downloads: List<Download>, actions: DownloadsActions, now: Instant = Instant.now()) {
    LazyColumn(Modifier.fillMaxSize().testTag(WaitingTags.LIST)) {
        item {
            Text(
                stringResource(R.string.waiting_explained),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = BvTheme.spacing.l, vertical = BvTheme.spacing.s),
            )
        }
        items(downloads, key = { it.jobId }) { WaitingRow(it, actions, now) }
    }
}

@Composable
private fun WaitingRow(download: Download, actions: DownloadsActions, now: Instant) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = BvTheme.spacing.l, vertical = BvTheme.spacing.s),
        verticalArrangement = Arrangement.spacedBy(BvTheme.spacing.xs),
    ) {
        Text(download.title.orEmpty(), style = MaterialTheme.typography.bodyLarge)
        download.playlists.firstOrNull()?.let {
            Text(
                stringResource(R.string.waiting_to_playlist, it.name),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        BvStatusChip(download.stage)
        val next = download.waitingUntil?.let { Duration.between(now, it).toMinutes().coerceAtLeast(0) }
        val left = WAITS.minus(Duration.between(download.date, now)).toDays().coerceAtLeast(0).toInt()
        Text(
            listOfNotNull(
                pluralStringResource(R.plurals.waiting_tried, download.attempts, download.attempts),
                next?.let { stringResource(R.string.waiting_next, it) },
                pluralStringResource(R.plurals.waiting_days_left, left, left),
            ).joinToString(" · "),
            style = BvTheme.type.numericSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow {
            if (download.chosenIn != null) {
                TextButton(onClick = { actions.onFromYouTube(download) }, modifier = Modifier.testTag(WaitingTags.FROM_YOUTUBE)) {
                    Text(stringResource(R.string.waiting_from_youtube))
                }
            }
            TextButton(onClick = { actions.onFindAnother(download) }) { Text(stringResource(R.string.waiting_find_another)) }
            TextButton(onClick = { actions.onCancel(download) }, modifier = Modifier.testTag(WaitingTags.CANCEL)) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    }
    HorizontalDivider()
}
