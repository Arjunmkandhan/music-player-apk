# Downloads and remote playlists

Open **Downloads** for individual files. In **Playlist downloads**, expand the statuses or open a playlist for individual tracks. Speed uses binary units. An estimate covers the current stream only. For paired MP4, video comes first, then audio, then local muxing. A missing total means Drop can show bytes and speed only. Very short transfers can finish before the first speed sample.

## How each source works

| Input | Benefit | Limit |
| --- | --- | --- |
| Public Spotify link | Metadata helps find the same recording on YouTube without requiring account credentials. | Matching adds search time. A low score needs review, and the result can be a different recording. Drop does not fetch Spotify audio. |
| YouTube or YouTube Music | Direct extraction skips the match. Playback and download choices can share a single extraction. | Signed URLs expire. Live or segmented streams may be playable with no direct file available. |
| Paired MP4 | Native muxing preserves quality without transcoding. | Two transfers and temporary storage are required. A single muxed file uses fewer steps. |

Use only media you have permission to save. Public import remains capped at 100 occurrences. A partial manifest cannot archive missing entries or mark a full sync. Sync, archive, purge and integrity recovery stay separate.

## Choosing audio

For a single song, open Download and select Audio. You can also paste a public link and choose a recording. The sheet shows each distinct direct file with its original format, bitrate, track name or language and file size when known. The picker skips unidentified formats and segmented manifests. FLAC appears only when the extractor reports a direct FLAC file. A Spotify link shows the formats of the selected YouTube match.

For playlists, preview the link and tap **Check audio formats**. This optional check may take time. It requests metadata for up to 100 occurrences, counts repeated songs independently and counts each format once per occurrence. It stops on provider cooldown. Low-confidence matches are unverified. Start an import without this check to use the usual automatic selection.

Choose a specific format to get its highest advertised bitrate. Missing formats are reported as unavailable unless you enable **Use best audio if unavailable**. Availability can change between the check and the transfer. Existing valid library files are kept. No audio transcoding is performed. WebM audio uses the audio-only suffix `.weba` so it remains in Songs after a rescan. Android playback and remote playlist validation depend on device support for the container and codec.

## What affects song speed

If the delay comes before any bytes arrive, check whether Drop is finding a match, resolving the recording or waiting for a provider cooldown. Parallel reads only help during the transfer. Smaller source files take less time at the same network speed. Drop keeps the selected file and bitrate.

For a single audio file of 2–32 MiB with a strong ETag and advertised byte ranges, Drop measures the first 750 ms of the response. If at least 2 MiB and an estimated 3.5 seconds remain, it can request the last 40% of the remaining bytes (up to 2 MiB) in parallel. This requires an unmetered network, no cooldown and at least three free media slots at the decision point. The extra request uses one of the existing five slots.

The original response keeps streaming. Drop accepts an exact 206 response for the same URL and ETag only after checking the range, encoding, length and overlapping bytes. A late or unusable response is discarded. A 429 starts provider cooldown. Progress counts each byte once, so the display can jump when the verified end is appended. A shared bandwidth limit can mean no gain or a slowdown, and discarded bytes consume data.

## Changes to the transfer path

- Previously single downloads reported every 512 KiB. That delayed feedback on slow links and caused frequent WorkManager writes on fast links. Both workers now sample elapsed time and bytes at 500 ms intervals, with boundary events. After the first interval each rate uses 65% previous speed and 35% new speed. A stalled read can leave the most recent sample on screen until data arrives or the request times out.
- Both workers use the shared OkHttp pool, 64 KiB read buffers, 128 KiB buffered writes and private staging files. An interrupted known-size response with a strong ETag can make one additional Range request with If-Range. Drop checks the exact offset, total and tag before appending. A full 200 replaces the file. Inconsistent responses fail closed. Cancellation and failed attempts discard staging files. Process death does not support byte-level resume.
- A separate coroutine reports the latest sample to WorkManager, so slow notifications do not pause reads. It finishes before the next phase. Cleanup scans for abandoned staging files are cached per directory for an hour (up to 64 directories per process).
- A rejected URL (403 or 410) allows one fresh extraction per attempt. Single downloads require the same compatible format. Playlist jobs retain their fallback policy and require a readable audio sample. Rate limits use provider cooldown and WorkManager backoff. Increasing parallelism can worsen throttling.
- Each playlist uses its configured 1–5 workers (default 2), with five simultaneous media requests across the process. A worker pass reuses a validated result for identical track identity, selected source and format. Every occurrence still gets its own Room mapping. Stream extraction stays serialized for batch workers and single URL refreshes.
- Room remains authoritative. Progress starts with the job snapshot and checks the indexed item row at completion. The worker reconciles the full job at the end. WorkManager carries active transfer snapshots keyed by item ID and attempt. The notification reports processed items, including failures and tracks needing review.

## Reproducible checks

Run the download JVM tests with `gradle :app:testDebugUnitTest --tests 'com.example.musicplayer.download.*'`. The fixtures use synthetic data. They measure work counts, not network throughput.

| Fixture | Original behavior | Current expectation |
| --- | --- | --- |
| 64 MiB in 1,024 chunks, 2 ms per chunk | 128 byte-triggered updates plus the initial event | 6 meter samples including start and end |
| Six-byte file interrupted after byte three with a strong validator | Drop the first three bytes and retry later | Request just the last three bytes when the host confirms the version |
| 100 entries in 50 matching pairs, concurrency 3 | One coroutine per occurrence. Simultaneous duplicates could download twice. | Three workers, 50 publications and 100 results |

### Local comparison with build 10

A loopback HTTP server served 4 MiB of synthetic bytes with a fixed strong ETag and byte ranges. Each response waited 10 ms per 8 KiB, and each progress report simulated 12 ms of work. After one warmup, median transfer time over five runs fell from 5.53 s to 3.62 s. Each output matched the input byte for byte. The slower profile used two requests per file in build 11. An unpaced server used one request in both builds. These timings exclude provider lookup and Android scheduling. The server limited each response separately, so this result cannot predict a shared network or provider limit.

On a device, compare repeated authorized files on the same network and record time to first byte, total duration and failures. Verify metered and unmetered behavior, cancellation, airplane mode, 429 cooldown, playback after muxing, rotation, background notifications, large text, an unwritable folder and upgrade from build 10. Check Spotify match review and both YouTube link types. Device and provider acceptance are pending.

## Code map

See `SourceUrlClassifier`, the provider manifest parsers, `BatchJobRepository`, `PlaylistBatchWorker`, `MediaDownloadWorker`, `BatchMediaTransfer.kt`, `AudioAcceleration.kt`, `DownloadFilePublisher` and `BatchMediaRegistrationRepository`. The [history](docs/HISTORY.md) covers persistence and state transitions. BATCH-14 stays out of scope.
