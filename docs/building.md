# Building from source

## What you need

* JDK 21
* The Android SDK, platform 37
* The Android NDK and CMake, for the FFmpeg audio decoder
* Git
* Linux, macOS or WSL. The FFmpeg decoder does not build directly on Windows

The latest [Android Studio](https://developer.android.com/studio) can install the SDK and the NDK for you.

## Get the code

Two libraries are Git submodules, so clone with `--recurse-submodules`:

```sh
git clone --recurse-submodules https://github.com/Shawn-0101/wave.git
cd wave
```

If you already cloned without them:

```sh
git submodule update --init --recursive
```

## Build

```sh
./gradlew :app:assembleFdroidDebug          # debug APK, installs beside the release app
./gradlew :app:testFdroidDebugUnitTest      # unit tests
./gradlew :app:assembleFdroidRelease        # release APK
```

The APKs are written to `app/build/outputs/apk/`.

| Flavour | Difference |
| --- | --- |
| `fdroid` | No Discord status and no update check |
| `default` | Includes both |

## Sign a release

Set these environment variables before you build a release. Without them, the release APK is unsigned.

| Variable | Description |
| --- | --- |
| `SIGNING_STORE_FILE` | Path to the keystore |
| `SIGNING_STORE_PASSWORD` | Password of the keystore |
| `SIGNING_KEY_ALIAS` | Name of the key |
| `SIGNING_KEY_PASSWORD` | Password of the key |

Never commit a keystore or these values.

The GitHub workflow in `.github/workflows/build.yml` signs with the repository secrets `KEYSTORE`
(the keystore file in Base64), `KEYSTORE_PASSWORD`, `KEY_ALIAS` and `KEY_PASSWORD`. A pushed tag that
starts with `v` creates a draft release with the APKs.

## Read before you change the code

* [Networking and the offline queue](networking-and-offline-queue.md)
