# RoKast Android DLNA protocol (v0.2)

RoKast runs a UPnP AV MediaServer on the Android device. The Roku is not paired with a RoKast channel: the user opens the existing Roku Media Player and browses the `RoKast Android` media server.

## Network

- HTTP: TCP port `8765`
- SSDP: UDP port `1900`, multicast discovery group `239.255.255.250`
- Device description: `GET /device.xml`
- ContentDirectory control: `POST /upnp/control/contentdirectory`
- ConnectionManager control: `POST /upnp/control/connectionmanager`
- Media resource: `GET /media/{media-id}` (HTTP Range is forwarded upstream when supported)
- Diagnostics: `GET /api/health`, `GET /api/queue`

## Browse tree

- Object ID `0`: root; returns the `Vídeos e mídias` container (ID `1`).
- Object ID `1`: returns the current Android media queue.
- Media items are exposed as DIDL-Lite `videoItem`, `audioItem`, or `photo` resources.

## Media behavior

The Android server proxies remote HTTP(S) resources so that the Roku receives a local-network URL and the Android can forward byte-range requests. Original media is preferred; this MVP does not transcode codecs. HLS/DASH manifests, authenticated sources, DRM, browser blob URLs, and codecs not supported by the target Roku remain limitations and require dedicated handling.

## User workflow

1. Connect Android and Roku to the same non-isolated Wi-Fi network.
2. Open RoKast and add a direct media URL or import an M3U list.
3. Keep RoKast open while the Roku reads media.
4. Open Roku Media Player on the TV.
5. Select Video, then `RoKast Android`, open `Vídeos e mídias`, and choose an item.

Roku Media Player navigation and the final Play/OK selection remain on the Roku remote. The public Roku documentation describes browsing a DLNA server and selecting a media item; it does not document a generic third-party command for auto-starting arbitrary media in Roku Media Player.
