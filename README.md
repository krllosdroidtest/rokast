# RoKast

RoKast is an open-source Android media browser and DLNA media server designed to share media with Roku TVs through the existing **Roku Media Player**. No custom RoKast channel is required on the Roku.

## v0.2.0 architecture

- Android: Kotlin + Jetpack Compose, WebView browser, basic media URL detection, M3U import, local HTTP proxy and UPnP AV/DLNA MediaServer.
- Roku: uses the Roku Media Player already installed or available from the Roku Channel Store.
- Discovery: Android advertises `RoKast Android` using SSDP on UDP 1900.
- Media: Roku Media Player browses the ContentDirectory catalog and requests the selected media from Android over HTTP on TCP 8765.
- Quality: original source is preferred. HTTP Range requests are forwarded to the origin where supported. This version does not yet transcode video.

## How to use

1. Connect the Android phone and Roku to the same Wi-Fi/LAN. Disable AP/client isolation if enabled by the router.
2. Open RoKast on Android and add a direct media URL or import an M3U playlist.
3. Keep RoKast open while the TV is browsing or playing the media.
4. Open **Roku Media Player** on the TV. If not installed, install it from the Roku Channel Store.
5. Select **Video** (or the matching media category), choose **RoKast Android**, open **Vídeos e mídias**, and select the item.

The Roku remote is used to browse and start playback. Roku's public documentation describes browsing a DLNA server and selecting the item; it does not document a generic third-party API to force-start arbitrary media inside Roku Media Player.

## Android build

Open the `android/` directory in Android Studio (AGP 8.7.3, Gradle 8.9, JDK 17). Or use the GitHub Actions workflow at `.github/workflows/build.yml` to produce a debug APK artifact.

## Current limitations

- The media URL detector is best-effort and cannot extract DRM-protected streams, `blob:` URLs, or sources hidden behind site-specific authentication.
- The current DLNA server relays HTTP(S) media and forwards byte-range requests; it does not transcode codecs yet.
- HLS/DASH compatibility depends on the Roku model and stream. Manifest rewriting/transcoding are future work.
- DRM-protected content is not supported by Roku Media Player.
- Both devices must be on the same local network and multicast traffic must be allowed.

## License

MIT. RoKast is an independent project and is not affiliated with Roku, Google, or the Web Video Cast application. Trademarks belong to their respective owners.
