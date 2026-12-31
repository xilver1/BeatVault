package com.beatvault.app.ui.files

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import dagger.hilt.android.qualifiers.ApplicationContext
import com.beatvault.app.R
import com.beatvault.app.files.FileCopyRunner
import com.beatvault.app.ui.common.UiMessage
import com.beatvault.app.ui.components.BvIconButton
import com.beatvault.core.files.FileCopies
import com.beatvault.core.files.SafCopyFolder
import com.beatvault.core.files.TrackShares
import com.beatvault.core.library.Track
import com.beatvault.core.network.AppError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import javax.inject.Inject

/*
 * Exporting the tracks' own files, as they were uploaded or downloaded and named by
 * their title: shared with another app (WhatsApp, the mail…), or saved in a folder
 * of the phone. Analyzed or not, and nothing of the analysis goes with them.
 */

object ExportFilesTags {
    const val BUTTON = "files.export"
    const val SHARE = "files.share"
    const val SAVE = "files.save"
    const val PREPARING = "files.preparing"
}

/** A folder picked with Android's own picker. */
data class PickedFolder(val uri: String, val name: String)

/** What a screen needs to export files. */
interface FileExport {
    /** What the picker gave, with its name; null if it can't be read. */
    fun folderAt(uri: String): PickedFolder?

    /** Queues the copy, which goes on with the app closed. */
    fun save(folder: PickedFolder, subfolder: String?, tracks: List<Track>)

    /** Brings the files to the phone, to hand them to another app. */
    suspend fun share(tracks: List<Track>, onProgress: (Int, Int) -> Unit): List<File>
}

/**
 * The folder is not kept for good: Android would then count it among the app's
 * folders, where the USB export looks for its stick. The picker opens where it was last.
 */
class AppFileExport @Inject constructor(
    @ApplicationContext private val context: Context,
    private val copies: FileCopies,
    private val shares: TrackShares,
    private val runner: FileCopyRunner,
) : FileExport {
    override fun folderAt(uri: String): PickedFolder? =
        SafCopyFolder.nameOf(context.contentResolver, uri.toUri())?.let { PickedFolder(uri, it) }

    override fun save(folder: PickedFolder, subfolder: String?, tracks: List<Track>) {
        copies.add(folder.uri, subfolder, tracks)
        runner.start()
    }

    override suspend fun share(tracks: List<Track>, onProgress: (Int, Int) -> Unit): List<File> = shares.prepare(tracks, onProgress)
}

data class ExportFilesState(
    /** Bringing the files to the phone to share them: how many of how many. */
    val preparing: Pair<Int, Int>? = null,
    /** Ready to hand to the app the user chooses. */
    val ready: List<File>? = null,
)

/** A screen's part in exporting: the files of the tracks it gives. */
class ExportFilesController(
    private val scope: CoroutineScope,
    private val export: FileExport,
    /** For a playlist, its name, which its folder takes. */
    private val subfolder: () -> String?,
    private val onMessage: (UiMessage) -> Unit,
) {
    private val _state = MutableStateFlow(ExportFilesState())
    val state: StateFlow<ExportFilesState> = _state.asStateFlow()

    private var sharing: Job? = null

    fun share(tracks: List<Track>) {
        if (tracks.isEmpty() || sharing?.isActive == true) return
        _state.value = ExportFilesState(preparing = 0 to tracks.size)
        sharing = scope.launch {
            try {
                val files = export.share(tracks) { done, total -> _state.update { it.copy(preparing = done to total) } }
                _state.value = ExportFilesState(ready = files.takeIf { it.isNotEmpty() })
            } catch (e: CancellationException) {
                _state.value = ExportFilesState()
                throw e
            } catch (_: TrackShares.NoRoomException) {
                _state.value = ExportFilesState()
                onMessage(UiMessage.NoRoomToShare)
            } catch (_: IOException) {
                _state.value = ExportFilesState()
                onMessage(UiMessage.Failed(AppError.Network))
            }
        }
    }

    fun cancelShare() {
        sharing?.cancel()
        _state.value = ExportFilesState()
    }

    /** The share sheet is open: what it got is the other app's now. */
    fun onShared() {
        _state.value = ExportFilesState()
    }

    /** In the folder just [picked]. */
    fun save(tracks: List<Track>, picked: String) {
        if (tracks.isEmpty()) return
        val folder = export.folderAt(picked) ?: PickedFolder(picked, picked.substringAfterLast("%3A").substringAfterLast('/'))
        export.save(folder, subfolder(), tracks)
        onMessage(UiMessage.FilesSaving(tracks.size, folder.name))
    }
}

/** What the share button can ask its screen for. */
class ExportFilesActions(
    val onShare: () -> Unit = {},
    /** In the folder just picked with Android's picker. */
    val onSave: (picked: String) -> Unit = {},
    val onCancelShare: () -> Unit = {},
    val onShared: () -> Unit = {},
)

/** The share button of a selection, or of a whole playlist: share, or save in a folder. */
@Composable
fun BvExportFilesButton(
    count: Int,
    state: ExportFilesState,
    actions: ExportFilesActions,
    description: String = stringResource(R.string.files_export),
) {
    val onShare = actions.onShare
    val onSave = actions.onSave
    val onCancelShare = actions.onCancelShare
    val onShared = actions.onShared
    var menu by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) onSave(uri.toString())
    }
    Box {
        Box(Modifier.testTag(ExportFilesTags.BUTTON)) { BvIconButton(R.drawable.ic_share, description) { menu = true } }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.files_share)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_share), contentDescription = null) },
                onClick = {
                    menu = false
                    onShare()
                },
                modifier = Modifier.testTag(ExportFilesTags.SHARE),
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.files_save)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_download), contentDescription = null) },
                onClick = {
                    menu = false
                    picker.launch(null)
                },
                modifier = Modifier.testTag(ExportFilesTags.SAVE),
            )
        }
    }
    state.preparing?.let { (done, total) ->
        AlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(R.string.files_preparing)) },
            text = {
                Column {
                    Text(stringResource(R.string.ongoing_count, done, total))
                    LinearProgressIndicator(
                        progress = { if (total > 0) done.toFloat() / total else 0f },
                        modifier = Modifier.fillMaxWidth().testTag(ExportFilesTags.PREPARING),
                    )
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = onCancelShare) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
    val context = LocalContext.current
    val ready = state.ready
    LaunchedEffect(ready) {
        if (ready != null) {
            shareFiles(context, ready)
            onShared()
        }
    }
}

/** Android's share sheet, with the files for whichever app the user picks. */
private fun shareFiles(context: Context, files: List<File>) {
    val authority = "${context.packageName}.files"
    val uris = files.map { FileProvider.getUriForFile(context, authority, it) }
    val types = files.map { MimeTypeMap.getSingleton().getMimeTypeFromExtension(it.extension.lowercase()) ?: "audio/*" }.distinct()
    val type = types.singleOrNull() ?: "audio/*"
    val send = if (uris.size == 1) {
        Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
    } else {
        Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList<Uri>(uris))
    }
    send.setType(type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    // So that the app picked may read them, not only the first.
    send.clipData = ClipData.newUri(context.contentResolver, files[0].name, uris[0]).apply {
        uris.drop(1).forEach { addItem(ClipData.Item(it)) }
    }
    try {
        context.startActivity(Intent.createChooser(send, null))
    } catch (_: ActivityNotFoundException) {
        // No app takes files: nothing to offer.
    }
}
