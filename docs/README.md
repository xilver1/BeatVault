# BeatVault documentation

BeatVault is a self-hosted music platform for DJs: ingest audio from anywhere, analyse it
(BPM, beat grids, waveforms), and export directly to Pioneer CDJ-compatible USB drives
without rekordbox or any proprietary desktop software. It runs on a home-built,
GitOps-managed Kubernetes cluster.

This folder documents how the system works. For an overview of the whole project and the
three repositories that make it up, start at the [top-level README](../README.md).

## Understanding the system

- **[Architecture & workflow](user_architecture.md)** — the components, and how ingestion
  and USB export flow through them, with sequence diagrams. The best starting point.

## Internals

For maintainers and contributors working on the application:

- **[Crates](technical_crates.md)** — the Rust library crates that hold BeatVault's core
  logic: the rekordbox format model (`bvault-core`), audio analysis (`bvault-analysis`),
  content-addressed storage (`bvault-store`), the metadata and job layers, auth, and more.
- **[Services](technical_services.md)** — the deployable backend services
  (`gateway`, `analysis-worker`, `export-builder`, `yt-dlp-ingest`,
  `soulseek-ingest`) that compose those crates.

## Android app

- **[Milestones and current status](android/milestones.md)** — what works today, what is left and
  how each milestone is verified (Spanish), with a video tour. Start here.
- **[Technical design](android/technical-design.md)** — architecture, backend changes and
  phased plan for the native Android client (Spanish).
- **[Visual design plan](android/visual-design-plan.md)** — how the visual design is defined
  without blocking development (Spanish).
- **[SoundCloud research](android/soundcloud-research.md)** — whether it can be a source: what it offers
  with and without an account, quality, and the state of the tools (Spanish). Nothing built yet.
- **[Bandcamp, Beatport, TIDAL and Spotify research](android/other-sources-research.md)** — what each one can
  give: purchases, playlists or nothing (Spanish). Of these, Spotify playlist imports are built (M18).
- **[DJing from the phone](dj/research.md)** — research, and the «Pinchar» mode built from it: two
  decks on the phone, with or without a DDJ-200 (Spanish).
- **[App README](../bvault-android/README.md)** — modules, build, and running it in the emulator
  against a local backend (Spanish).
- **[API contract](../bvault-app/api/openapi.yaml)** — OpenAPI 3.1 spec of the gateway and
  export-builder, current and proposed endpoints.

## By layer

Each repository carries its own README with depth on that layer:

- **[bvault-app](../bvault-app/README.md)** — the application and CLI.
- **[bvault-infra](../bvault-infra/README.md)** — how the cluster is provisioned and configured.
- **[bvault-manifests](../bvault-manifests/README.md)** — how workloads are deployed via GitOps.