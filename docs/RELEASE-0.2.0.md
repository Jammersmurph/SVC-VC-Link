# SVC-VC Link 0.2.0

**One server JAR for Minecraft 1.21.1** on NeoForge 21.1.x or Fabric Loader 0.16.14+ with Fabric API. Install Java 21 and Simple Voice Chat 2.6.x for your loader. Players need only Simple Voice Chat.

[Installation](https://jammersmurph.github.io/svc-vc/install.html) · [Discord](https://jammersmurph.github.io/svc-vc/discord.html) · [Fluxer](https://jammersmurph.github.io/svc-vc/fluxer.html) · [Self-hosting](https://jammersmurph.github.io/svc-vc/self-hosted.html)

## What's new

- Connect Discord and Fluxer independently or run both. Fluxer voice requires Linux x86-64 and a LiveKit-enabled instance. Peer-to-peer rooms are unsupported.
- Restrict external channels for password-protected groups to staff roles and bridge bots. Administrators can bypass those permissions. Group passwords stay in Minecraft.
- Restore idle bots’ original nicknames, including after restarts.
- Manage both platforms through `/svcvc` and one private configuration file.

## Upgrade from 0.1.0

Stop the server and back up `config/`. Remove the previous bridge JAR and install `SVC-VC-Link-1.21.1-0.2.0.jar` in `mods/`. Leave legacy configuration files in place for first-run import into `config/svcvclink.json`. The `/svcdvc` alias still works.

## Known issue

Fluxer → Minecraft audio delivery has been reported inconsistent. A ready gateway does not confirm audio playback. Compare `/svcvc fluxer status` before and after someone speaks in the matching channel. [Report the counters and your loader version](https://github.com/Jammersmurph/svc-vc/issues) without tokens or configuration files.
