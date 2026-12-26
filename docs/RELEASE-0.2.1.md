# SVC-VC Link 0.2.1

This patch addresses missing Fluxer → Minecraft playback. The bridge now decodes each Fluxer speaker separately and re-encodes the audio with Simple Voice Chat as 20 ms, 48 kHz mono frames. It flushes playback after a pause and keeps active streams across routine route refreshes.

**Upgrade:** Stop the server, replace the previous bridge JAR with `SVC-VC-Link-1.21.1-0.2.1.jar` and start Minecraft. Keep your existing `config/svcvclink.json`. The same JAR supports NeoForge and Fabric for Minecraft 1.21.1.

**Check playback:** Have a friend speak in the matching Fluxer channel and run `/svcvc fluxer status`. Compare `decoded`, `invalid Opus` and `speech sent` before and after. `speech sent` counts non-silent frames submitted to SVC, not confirmed playback on a player's device.

Tested locally with synthetic speech through encrypted and unencrypted LiveKit rooms and Simple Voice Chat’s codec. [Fluxer setup and troubleshooting](https://jammersmurph.github.io/svc-vc/fluxer.html)
