# RoKast architecture decision record

## Decision
RoKast ships as an Android application only. It does not require a custom channel, sideloaded package, or BrightScript/SceneGraph code on the Roku. The receiver is the existing Roku Media Player.

## Why DLNA
Roku's official support documentation says Roku Media Player can browse media servers on the local network using DLNA. The Android phone therefore advertises a UPnP AV MediaServer and exposes its media catalog. The TV discovers and browses the server from inside Roku Media Player.

## Responsibilities
- Android: web browsing, best-effort media discovery, M3U import, catalog, HTTP proxy, byte-range forwarding, SSDP advertisement, UPnP ContentDirectory and metadata.
- Roku Media Player: network server browsing, media decoding/rendering, user selection and playback controls.

## Deliberate limitation
This design does not provide universal push-to-play. The public Roku Media Player workflow is browse/select/play. ECP provides device discovery and remote-control endpoints, but Roku's current documentation also states restrictions on third-party mobile applications sending ECP commands. RoKast therefore does not depend on ECP to force-launch media.

## Automatic quality strategy
1. Prefer the original source URL and preserve its bytes.
2. Forward HTTP Range requests so clients can seek when the origin supports ranges.
3. Do not claim codec compatibility based solely on the file extension.
4. Add capability probing and optional transcoding in a later version. Transcoding must be tested against the specific Roku model and source codec.
