package com.beatvault.engine.export

const val SERVER = "https://192.168.0.200.nip.io"
const val USER = "3c0e9a4e-1b7f-4a63-9c39-6a2b1f2d7e10"
val OWNER = UsbMerger.Owner(SERVER, USER)

/** 16-hex-char hashes that sort in the order of [n]. */
fun h(n: Int): String = n.toString(16).padStart(16, '0')

fun state(
    playlists: List<UsbPlaylist>,
    tracks: Map<String, Int> = playlists.flatMap { it.hashes }.distinct().sorted()
        .mapIndexed { i, hash -> hash to i + 1 }.toMap(),
    files: Map<String, FileRecord> = emptyMap(),
    exportedAt: String = "2026-12-01T20:00:00Z",
    server: String = SERVER,
    userId: String = USER,
) = UsbState(
    server = server,
    userId = userId,
    exportedAt = exportedAt,
    appVersion = "0.1.0",
    tracks = tracks.mapValues { (hash, id) -> UsbTrack(id, "Contents/$hash.mp3") },
    playlists = playlists,
    files = files,
)
