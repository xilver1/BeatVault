# BeatVault Services Technical Documentation

The `bvault-app/services/` directory contains the deployable applications that form the BeatVault backend. These services rely heavily on the library functions provided by the `crates/` to enforce business logic and communicate via PostgreSQL and a shared filesystem (the `music-store`).

## `gateway`
**Responsibility:** The primary HTTP API and public entry point for BeatVault.

**Key Technical Details:**
- Built with `axum` and `tokio`.
- Handles all user authentication flows, interacting with `bvault-auth` and `bvault-meta`.
- **Database Migrations:** The `gateway` is the authoritative owner of the database schema. It runs `sqlx` migrations on startup before binding the HTTP port.
- **Job Enqueueing:** Accepts requests to analyze tracks or ingest media, creating entries in the `bvault-jobs` queue for worker processes to consume.
- **YouTube downloads:** `GET /ingest/ytdlp` lists a user's downloads whichever client asked for them, each with the track it became. Destination playlists are stored with the job (`job_playlists`) and applied by the gateway on success, so no client has to stay connected.
- The HTTP contract is described in [`bvault-app/api/openapi.yaml`](../bvault-app/api/openapi.yaml).
- **Audio:** `GET /tracks/{hash}/raw` serves byte ranges, so players can seek, `/waveform` a 400-column picture of the track, and `/waveform/detail` all of it (150 columns a second, packed).
- **Marks:** `GET`/`PUT /tracks/{hash}/marks` keep each user's hot cues and beat grid on top of the shared analysis; exports apply them.
- **Sessions** are extended while in use, up to a year after login. Users can list their devices and sign one out.
- **Downloads:** `GET /downloads` lists every download, from YouTube or Soulseek; one can be retried, or cancelled before it starts.
- **Soulseek:** `/soulseek/searches` queues searches and downloads for `soulseek-ingest`; it answers 503 on a server without an account.
- **Spotify imports:** `POST /imports` reads a playlist through `yt-dlp-ingest`, then checks every track on YouTube and searches it on Soulseek at the same time. `GET /imports/{id}` shows what was found; `POST /imports/{id}/plan` downloads what the user chose, each from where they chose.
- USB exports are not the gateway's: the ingress sends `/exports` straight to the `export-builder`.

## `analysis-worker`
**Responsibility:** Asynchronous, CPU-heavy audio analysis processor.

**Key Technical Details:**
- Runs a continuous "claim loop" pulling jobs from the PostgreSQL `bvault-jobs` queue.
- Executes the decoding and analysis in `bvault-analysis`: beat grid, waveforms and sound quality.
- Writes the result, `analysis.json`, to the `ArtifactStore`. The `ANLZ` files are not made here: they depend on the USB's layout, so the `export-builder` renders them from it.
- Designed to be horizontally scalable; multiple worker pods can run concurrently, governed by PostgreSQL row-level locks on the jobs table.

## `export-builder`
**Responsibility:** Constructs the final USB export directory structure and manifest.
- `POST /exports` takes the server's playlists, or the exact content a client wants on its USB along with the track ids already there, and reports the tracks it had to leave out.
- `POST /exports/inspect` reads the `export.pdb` of a USB and returns its playlists and tracks.
- The manifest lists files in the order they are safe to write, each with a checksum, so clients copy only what changed. Exports are dropped after 24 hours without use.

**Key Technical Details:**
- Also an `axum` web service, usually internal-facing or exposed specifically for export requests.
- Uses `bvault-export` to generate the `.pdb` database, the `ANLZ` files and the folder layout in a temporary staging directory, applying each user's cues and grids.
- Serves the generated `Manifest` back to the client (the Android app or `bvault-cli`), which pulls the files it lacks (from the `RawStore` or the staging directory) down to the USB drive.
- Performs periodic cleanup of stale export directories in the staging area to prevent disk exhaustion.

## `yt-dlp-ingest`
**Responsibility:** A specialized Python service for downloading and ingesting media from external sources like YouTube.

**Key Technical Details:**
- **Why Python?** To leverage the official `yt-dlp` library directly, ensuring maximum compatibility and keeping up-to-date with frequent extractor patches.
- Operates as a worker, pulling ingestion jobs from the `gateway` via an internal endpoint.
- Downloads the media, extracts the audio to MP3 using `ffmpeg`, and uploads it back to the `gateway`'s standard upload endpoint.
- Also answers the gateway's questions on behalf of a user: searches, the videos of a playlist, the user's own playlists and the tracks of a public Spotify playlist. These have threads of their own, so they don't wait for downloads.
- **YouTube checks** (`youtube_check` jobs): for a Spotify track, which video is the recording, by hearing candidates against Spotify's 30-second preview.
- Reports the outcome to the gateway, including the hash of the resulting track.
- **Retries:** a failed download is retried with a random backoff, each time with another mix of YouTube player clients: up to 11 attempts (`MAX_RETRIES`, default 10, plus the first), but only 3 for a video YouTube reports as unavailable (`UNAVAILABLE_ATTEMPTS`). Private or age-restricted videos fail at once.
- Uses advanced techniques (e.g., impersonation, PO tokens) to bypass bot-detection measures on streaming platforms. Limits concurrency internally to prevent memory/CPU starvation.

## `soulseek-ingest`
**Responsibility:** Finds music on the Soulseek network and downloads what the user picks.

**Key Technical Details:**
- Claims two kinds of jobs from the PostgreSQL queue: searches and downloads. It shares its pod with [slskd](https://github.com/slskd/slskd), the Soulseek client, whose API listens only inside the pod.
- A search in the user's own words goes to a language model through an OpenAI-compatible gateway. The model can search Soulseek, look names up on YouTube and present results; it can't download. Code, not the model, checks the format and bitrate, and only files that really came up can be presented. A search by exact words needs no model.
- Equal files of several users are one track with several sources. A download tries them in turn.
- Every file is decoded whole before it is uploaded to the `gateway`: its length and its spectrum must match what was promised.
- Runs as a single pod, because an account allows one session.
- `evaluate` measures the model on requests with a known answer, and `simulate` stands in for slskd, to develop without an account.
