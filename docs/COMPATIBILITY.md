# Server compatibility — 0.3.0 preview

Choose **one** of four JARs from the [preview release](https://github.com/Jammersmurph/SVC-VC-Link/releases). The stable **0.2.1** download is for Minecraft **1.21.1** on Fabric and NeoForge only.

- **Paper, Purpur, Spigot or Folia:** use `bukkit`. The plugin automatically switches schedulers on Folia.
- **NeoForge:** use `neoforge` for all listed versions.
- **Forge:** use `forge` for both listed versions.
- **Fabric:** use `fabric` for all listed versions. Fabric Loader selects the matching implementation automatically. Remove any earlier bridge JAR before upgrading.

Install SVC-VC Link **once, on the server**. Install [Simple Voice Chat](https://modrinth.com/plugin/simple-voice-chat/versions) (SVC) for the same Minecraft version and platform alongside it. Players use their regular SVC client.

| Server | Folder | Minecraft targets |
| --- | --- | --- |
| Paper | `plugins/` | 1.18.2, 1.19.2, 1.19.4, 1.20.1, 1.20.4–1.20.6, 1.21–1.21.1, 1.21.3–1.21.11, 26.1.1–26.1.2, 26.2, 26.3 |
| Purpur | `plugins/` | 1.18.2, 1.19.4, 1.20.1, 1.20.6, 1.21–1.21.1, 1.21.3–1.21.11, 26.1.2, 26.2, 26.3 |
| Folia | `plugins/` | 1.20.6, 1.21.4–1.21.6, 1.21.8, 1.21.11, 26.1.2, 26.2, 26.3 |
| Spigot | `plugins/` | 1.21.1 |
| Fabric | `mods/` | 1.16.5, 1.18.2, 1.19.2–1.19.4, 1.20–1.20.6, 1.21–1.21.11, 26.1–26.1.2, 26.2, 26.3, 26.4, 26.4.1 |
| NeoForge | `mods/` | 1.20.5–1.20.6, 1.21–1.21.11, 26.1–26.1.2, 26.2, 26.3, 26.4, 26.4.1 |
| Forge | `mods/` | 1.19.2, 1.20.1 |

Some plugin server projects skip Minecraft releases. The table lists available server builds targeted by this preview. Treat 26.4 and 26.4.1 as experimental. SVC 2.6.28 used its Spigot fallback on Paper 26.4.1 beta.

## Requirements

- **Java:** use Java 21 for the listed 1.x versions and Java 25 for 26.x. The bridge needs Java 21 even on older servers.
- **Plugin servers:** use the Bukkit SVC plugin (tested with 2.6.28).
- **Fabric:** add [Fabric API](https://modrinth.com/mod/fabric-api) for your game version. Use Loader 0.16.14 or newer through Minecraft 1.21.8, 0.18.4+ for 1.21.9–1.21.11 and 0.20.1+ for 26.x.
- **NeoForge and Forge:** use the loader for the exact Minecraft release. Forge tests used 43.5.2 and 47.4.32.
- **Fluxer voice:** Linux x86-64 and LiveKit. [Self-hosted setup](https://jammersmurph.github.io/svc-vc/self-hosted.html).

Use SVC 2.6.x where available. For Fabric and NeoForge builds with an older embedded API, use these SVC releases:

| Minecraft | Simple Voice Chat |
| --- | --- |
| 1.19.3 | 2.4.11 |
| 1.19.4, 1.20.2, 1.20.5 | 2.5.12 |
| 1.20.3 | 2.4.29 |
| 1.20.4, 1.20.6 | 2.5.22 |
| 1.21.2 / 1.21.3 / 1.21.6 | 2.5.24 / 2.5.31 / 2.5.32 |

For **1.20 Fabric**, use the 1.20.1 builds of SVC 2.6.28 and Fabric API 0.92.13. For **1.21.7**, use the 1.21.8 SVC 2.6.28 build for your loader. These builds explicitly include the earlier game version in their metadata. On **1.21.9**, tests used SVC 2.6.4.

## Check your installation

Start the server and look for `Registering events for 'svcvclink'`, `SVC group persistence adapter verified` and `SVC virtual-member packet adapter verified`. Run `/svcvc discord status` and `/svcvc fluxer status`. New installations start with both providers disabled. The private file is `config/svcvclink.json` in the server directory on all platforms.

Dedicated-server checks cover startup, SVC adapters, configuration, commands, reload and shutdown. The compatibility matrix was tested with version-specific builds and the bundles were checked on representative servers. Follow the [in-game test](TESTING.md#dedicated-server-test) before switching a live server.
