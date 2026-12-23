# WLAB Client SDK

Wedderburn Labs fork of [traccar/traccar-client-sdk](https://github.com/traccar/traccar-client-sdk), by Anton Tananaev and contributors, Apache License 2.0. The changes below are offered upstream. `main` here follows upstream, and our work sits on top of it.

## Names

| | Upstream | This fork |
|---|---|---|
| Repository | `traccar/traccar-client-sdk` | `wedderburn-labs/wlab-client-sdk` |
| npm package | `react-native-traccar-client-sdk` | `wlab-client-sdk` |
| Maven | `org.traccar:traccar-client-sdk` | `za.co.wlab:wlab-client-sdk` |

Code identifiers stay as upstream so merges stay clean and the licence and copyright notices stay accurate: the `org.traccar` packages, the `TraccarClientSDK` framework and the `TraccarClientSdk` native module.

## What changed from upstream

All of it is additive. With `batch.enabled` left off, and without calling `queuePosition`, the SDK behaves as upstream does.

- **Batched uploader** (`Config.batch`, `HttpBatchUploader`, `BatchEncoder`): one gzip JSON array per request, up to 500 positions or 1 MB uncompressed. The newest fix goes first, then the backlog oldest to newest. Only ids in the response's `accepted` list are deleted. Sends after a gap in coverage are spread by a random delay, and the shared HTTP client reuses its connection.
- **Queue status** (`Tracker.queueStatus`, `getQueueStatus` in React Native): counts of queued and rejected positions.
- **Offline one-off position** (`Tracker.queuePosition`, `queuePosition` in React Native): stored before it is sent, so an SOS survives no signal and app restarts. Alarms lead every batch and skip the flush delay and jitter.
- **Queue schema** (migration `3.sqm`): each queued position keeps a client id, its device, alarm, motion, extras and rejection reason. Keeping the device means a later config change can't relabel a position, on either upload path. A row with no device, which only an upgrade from upstream leaves, is never sent: at startup it is kept and marked rejected with the reason `no_device`.
- **Low-power watch while stationary** (iOS, `RegionDetector`): while tracking is paused, a coarse location watch runs beside the region, so iOS keeps the app running and a fix clearly outside the spot resumes tracking. Without it, iOS could end the app overnight and the region exit never arrived.
- **Tracker restored at app launch** (iOS, `react-native/ios/WlabLaunchRestore.m`): when the app launches, the tracker comes back from its saved settings straight away, before any JavaScript runs. iOS can end a tracking app and launch it again in the background when the device moves. On 10 Nov 2026 that launch waited for sign-in and a server call, and a whole drive was missed.
- **Cached fixes ignored** (iOS, `IosLocationSource`, `RegionDetector`): a fix more than 60 s old when it arrives is iOS's cached location. It no longer resumes tracking or gets uploaded. Before, a fix from hours earlier, 300 m away, did both.
- **Heartbeat while still** (iOS, `RegionDetector`): with `heartbeatIntervalSeconds` set, the low-power watch checks in on a timer. Upstream's `IosBackgroundHeartbeat` background task is no longer used. It was never registered at launch, and iOS chooses when such tasks run.
- **Why the app ended** (Android, `getExitReasons` in React Native): Android's own record of why the app's processes last ended, newest first. A Samsung ended a tracking app every 72 hours with nothing in the SDK log; this names the cause.
- **Still without motion reports** (Android, `StillFilter`): microG answers "success" to motion requests and sends none, so tracking never paused and a still phone sent every 5 s. Until a first motion report comes, stillness is judged from the fixes: location keeps running, and one position goes every `heartbeatIntervalSeconds` until the phone moves. It never pauses tracking, because nothing on such a phone would wake it.
- **Extras on single uploads** (`HttpUploader`): with batching off, `extras` go as plain form parameters, for example `alarm=sos&sosId=<id>`. A name the uploader already sends is skipped, so an extra can't replace `id`.

Files changed from upstream: `git diff upstream/main...main --stat`.

Fork-only, not for upstream: this file, `.github/workflows/wlab.yml`, `scripts/package-react-native.sh`, the names above, the Kotlin target below, and the repository guard in `.github/workflows/release.yml`.

## Kotlin target

The SDK builds with Kotlin 2.4 but targets language and API 2.3 and stdlib 2.3.x (`consumer-kotlin` and `consumer-stdlib` in `gradle/libs.versions.toml`). Expo 58 compiles with Kotlin 2.2, which reads metadata up to 2.3 only. Every dependency must stay at stdlib 2.3.x or lower for the same reason. `smoke-android` fails if one moves past it.

## Wire format

```
POST <serverUrl>/
Content-Type: application/json
Content-Encoding: gzip

[{ "id": "<uuid>", "device_id": "<id>", "location": {
     "timestamp": "2026-11-05T09:30:00.250Z",
     "coords": { "latitude": 0, "longitude": 0, "accuracy": 0, "speed": 0, "heading": 0, "altitude": 0 },
     "is_moving": true,
     "battery": { "level": 0.82, "is_charging": false },
     "event": "sos", "alarm": "sos",
     "extras": { "sosId": "…" } } }]

200 { "accepted": ["<uuid>"], "rejected": [{ "id": "<uuid>", "reason": "…" }] }
```

- `speed` is metres per second. Unknown `accuracy`, `speed` and `heading` are `-1`; unknown `altitude` is `0`.
- `coords`, `battery`, `event`, `alarm` and `extras` are left out when there is nothing to send, never sent as null.
- A rejected position is kept, marked and not re-sent, unless its `reason` starts with `retry`.
- 413 halves the batch. Any other failure keeps everything and backs off, and `Retry-After` is obeyed.

## Using a release

Releases are built by `.github/workflows/wlab.yml` when a `v*-wlab.*` tag is pushed. The job only runs after the tests and a smoke build on both platforms pass.

The React Native package is a tarball on the GitHub release that already contains the Android SDK and the iOS XCFramework, so nothing else is fetched and no credentials are needed:

```json
"wlab-client-sdk": "https://github.com/wedderburn-labs/wlab-client-sdk/releases/download/v1.1.4-wlab.1/wlab-client-sdk-1.1.4-wlab.1.tgz"
```

The Maven Central, pub.dev and npm publishing in `release.yml` does not run in this fork. The Flutter plugin is not used here and still points at upstream.

## Tests

```bash
./gradlew :core:testAndroidHostTest
./gradlew :core:iosSimulatorArm64Test
```
