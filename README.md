# <img src="minecraft/src/main/resources/svcvc.png" alt="" width="52"> SVC-VC Link

Connect Minecraft [Simple Voice Chat](https://modrinth.com/plugin/simple-voice-chat) groups to **Discord**, **Fluxer**, or both. The server creates matching voice channels. Players see who’s talking and adjust individual volumes in their usual group screen.

**[Download 0.2.1](https://github.com/Jammersmurph/SVC-VC-Link/releases/latest) · [Website](https://jammersmurph.github.io/svc-vc/) · [Support](https://github.com/Jammersmurph/svc-vc/issues)**

## Get started

1. [Check server compatibility](docs/COMPATIBILITY.md). The [0.2.2 preview](https://github.com/Jammersmurph/SVC-VC-Link/releases) goes in `plugins/` on Paper, Purpur or Spigot and `mods/` on Fabric or NeoForge. Install matching Simple Voice Chat on the server and clients. Fabric also needs Fabric API.
2. Set up [Discord](https://jammersmurph.github.io/svc-vc/discord.html), [Fluxer](https://jammersmurph.github.io/svc-vc/fluxer.html) or [self-hosted Fluxer](https://jammersmurph.github.io/svc-vc/self-hosted.html). Fluxer requires Linux x86-64 and LiveKit.
3. Start a group. Each platform needs one bot per simultaneous Minecraft participant. Check `/svcvc discord status` (`/svcvc status` on 0.2.1) or `/svcvc fluxer status`.

Keep `config/svcvclink.json` private. [Upgrading from SVC-DVC-Link?](docs/CONFIG.md)

[Release notes](docs/RELEASE-0.2.1.md) · [Build and test](docs/TESTING.md) · [PolyForm Shield 1.0.0](LICENCE.md) · [Required notice](NOTICE) · [Third-party notices](THIRD-PARTY-NOTICES.md)
