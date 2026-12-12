# RoKast roadmap

## v0.2.0 — Android DLNA server
- [x] Remove dependency on a custom RoKast Roku channel from the target architecture.
- [x] Advertise an UPnP MediaServer over SSDP.
- [x] Expose device description, ContentDirectory Browse, ConnectionManager and DIDL-Lite catalog.
- [x] Proxy HTTP(S) media resources and forward byte-range requests.
- [x] Update Android casting screen with Roku Media Player instructions.
- [x] Android-only GitHub Actions build workflow.
- [ ] Validate discovery and browsing on physical Roku Media Player devices.
- [ ] Validate byte-range seeking and media formats on Roku hardware.

## Next
- Add Android Storage Access Framework local-file sharing with persistent URI permissions.
- Parse M3U/M3U8 playlists into named groups and expose channel categories in the DLNA tree.
- Add XMLTV EPG parsing and channel/program metadata.
- Add source compatibility probing and automatic quality/transcode decision.
- Add optional FFmpeg-based transcoding for incompatible codecs (with licensing/build-size review).
- Improve HLS/DASH proxying and rewrite segment/manifest URLs where supported.
- Add media artwork, subtitles and external SRT/VTT sidecars.
- Add playback diagnostics and a Roku compatibility report.

## Known limitations
- Roku Media Player requires the user to browse to the DLNA server and select a file; this integration does not force-start playback.
- DRM-protected streams are not supported by Roku Media Player.
- Direct HLS/DASH playback depends on the exact Roku model, container, codec and server response; this MVP does not rewrite adaptive-stream manifests.
- The current server relays source bytes; it does not yet transcode codecs.
- Some Android devices or Wi-Fi routers block multicast/peer-to-peer traffic. Both devices must be on the same LAN without client isolation.
