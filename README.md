[![Test](https://github.com/kid1412621/subspace/actions/workflows/test.yml/badge.svg)](https://github.com/kid1412621/subspace/actions/workflows/test.yml)

[![Build, Release](https://github.com/kid1412621/subspace/actions/workflows/release.yml/badge.svg)](https://github.com/kid1412621/subspace/actions/workflows/release.yml)

Subspace is an android app which is able to
remote
control [BitTorrent clients](https://en.wikipedia.org/wiki/Glossary_of_BitTorrent_terms#Client)
includes [qBittorrent](https://www.qbittorrent.org/) (
wip), [Transmission](https://transmissionbt.com/) (planned).

# Project setup

## Local Dev

Start the pinned backend test servers with Docker Compose.

```sh
docker compose -p subspace-test up -d --wait qbittorrent4 qbittorrent5 transmission
```

| Service | Host endpoint | Fresh-volume credentials |
|---|---|---|
| qBittorrent 4.4.0 | `http://127.0.0.1:18080` | `admin` / `adminadmin` |
| qBittorrent 5.0.0 | `http://127.0.0.1:18081` | `admin` / temporary password from `docker compose -p subspace-test logs qbittorrent5` |
| Transmission 4.1.0 | `http://127.0.0.1:19091/transmission/rpc` | `subspace` / `subspace-test` |

Use `10.0.2.2` in place of `127.0.0.1` from the standard Android Emulator. If host loopback is unreachable from the emulator, run `adb reverse tcp:19091 tcp:19091` and use the loopback address in the app. The fixtures publish only loopback HTTP ports and retain their own data in named volumes. The Transmission health check retries the session-ID challenge and verifies that `session_get` reports RPC API 6.0.0 or later.

Stop the test project with `docker compose -p subspace-test --profile test down`.

## Build Release

1. Add `google-services.json` to app directory:

    ```bash
    cat << EOF > app/google-services.json
    {
      "project_info": {
        "project_number": "0",
        "project_id": "id",
        "storage_bucket": "bucket"
      },
      "client": [
        {
          "client_info": {
            "mobilesdk_app_id": "app-id",
            "android_client_info": { "package_name": "me.nanova.subspace" }
          },
          "api_key": [{"current_key": "key"}]
        }
      ]
    }
    EOF
    ```

2. Create `keystore.jks` and `keystore.properties` to project root directory:

   keystore.jks:

    ```bash
    keytool -genkey -v -keystore keystore.jks -keyalg RSA -keysize 2048 -validity 10000 -alias my-alias 
    ```

   keystore.properties:

    ```bash
    cat << EOF > keystore.properties
    storeFile:keystore.jks
    storePassword:fake-password
    keyAlias:my-alias
    keyPassword:fake-password
    EOF
    ```

# Server compatibility

Subspace requires **qBittorrent 4.4.0 or later** with the Web UI enabled. The app uses the server-side tag filter in `/api/v2/torrents/info`, available in qBittorrent 4.4.0. See the [4.4.0 torrent list implementation](https://github.com/qbittorrent/qBittorrent/blob/release-4.4.0/src/webui/api/torrentscontroller.cpp#L233-L261).

| qBittorrent version | Paused list filter | Start torrent | Stop torrent |
|---|---|---|---|
| 4.4.0 through 4.x | `paused` | `resume` | `pause` |
| 5.0.0 or later | `stopped` | `start` | `stop` |

The Android account form checks for **Transmission 4.1.0 or later** and JSON-RPC 2.0 with `rpc_version_semver` **6.0.0 or later**. Enter the server base URL or the full RPC URL. The app reports compatibility, and saving Transmission accounts is still in development. See the [Transmission 4.1.0 RPC specification](https://github.com/transmission/transmission/blob/4.1.0/docs/rpc-spec.md).

# Torrent state mapping

Subspace maps each torrent's API state to a display label. Transmission support is planned, and the column describes the current status mapper.

| Display label | Supported qBittorrent versions | Transmission RPC status |
|---|---|---|
| Downloading | `downloading`, `metaDL`, `forcedMetaDL`, `forcedDL` | `4` |
| Seeding | `uploading`, `forcedUP` | `6` |
| Completed | `pausedUP` before 5.0, `stoppedUP` from 5.0 | `0` at full progress |
| Paused | `pausedDL` before 5.0 | — |
| Stopped | `stoppedDL` from 5.0 | `0` below full progress |
| Stalled | `stalledDL`, `stalledUP` | — |
| Queued | `queuedDL`, `queuedUP` | `1`, `3`, `5` |
| Checking | `checkingDL`, `checkingUP`, `checkingResumeData` | `2` |
| Allocating | `allocating` (recognized legacy state) | — |
| Moving | `moving` | — |
| Error | `error`, `missingFiles` | — |
| Unknown | `unknown` | Unrecognized numeric status |

Transmission also exposes separate stall and error fields. Its stall indicator uses an idle threshold when queue stall detection is enabled. See the [Transmission 4.1.0 torrent accessor](https://github.com/transmission/transmission/blob/4.1.0/docs/rpc-spec.md#33-torrent-accessor-torrent_get).

## qBittorrent list filters

The list uses the server's `all`, `active`, `downloading`, `seeding`, `completed`, `stalled`, and `errored` filters. A completed torrent can still be seeding, and the Paused selection includes both complete and incomplete torrents that the server reports as stopped. See the [4.6.7 filter implementation](https://github.com/qbittorrent/qBittorrent/blob/release-4.6.7/src/base/torrentfilter.cpp) and the [5.0.0 filter implementation](https://github.com/qbittorrent/qBittorrent/blob/release-5.0.0/src/base/torrentfilter.cpp).
