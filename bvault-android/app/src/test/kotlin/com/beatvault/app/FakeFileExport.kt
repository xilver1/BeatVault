package com.beatvault.app

import com.beatvault.app.ui.files.FileExport
import com.beatvault.app.ui.files.PickedFolder
import com.beatvault.core.library.Track
import java.io.File

/** Keeps what was asked: saves and shares go nowhere. */
class FakeFileExport : FileExport {
    val saved = mutableListOf<Triple<PickedFolder, String?, List<String>>>()
    val shared = mutableListOf<List<String>>()

    override fun folderAt(uri: String): PickedFolder = PickedFolder(uri, uri.substringAfterLast('/'))

    override fun save(folder: PickedFolder, subfolder: String?, tracks: List<Track>) {
        saved += Triple(folder, subfolder, tracks.map { it.hash })
    }

    override suspend fun share(tracks: List<Track>, onProgress: (Int, Int) -> Unit): List<File> {
        shared += tracks.map { it.hash }
        return tracks.map { File("${it.hash}.mp3") }
    }
}
