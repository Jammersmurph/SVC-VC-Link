# Server compatibility — 0.2.2 preview

Get the universal JAR from the [latest development pre-release](https://github.com/Jammersmurph/SVC-VC-Link/releases). The stable **0.2.1** download is for Minecraft **1.21.1** on Fabric and NeoForge only.

Install SVC-VC Link **once, on the server**. Install [Simple Voice Chat](https://modrinth.com/plugin/simple-voice-chat/versions) (SVC) for the same Minecraft version and platform alongside it. Players use their regular SVC client.

| Server | Folder | Minecraft versions checked on dedicated servers |
| --- | --- | --- |
| Paper | `plugins/` | 1.18.2, 1.19.2, 1.19.4, 1.20.1, 1.20.4, 1.20.6, 1.21.1, 1.21.4, 1.21.5, 1.21.8, 1.21.10, 1.21.11, 26.1.2, 26.2, 26.3 |
| Purpur | `plugins/` | 1.18.2, 1.19.4, 1.20.1, 1.20.6, 1.21.1, 1.21.11, 26.1.2, 26.3 |
| Spigot | `plugins/` | 1.21.1 |
| Fabric | `mods/` | 1.19.2, 1.20, 1.20.1, 1.21, 1.21.1, 1.21.4, 1.21.5, 1.21.7, 1.21.8, 1.21.9, 1.21.10, 1.21.11 |
| NeoForge | `mods/` | 1.21, 1.21.1, 1.21.4, 1.21.5, 1.21.7, 1.21.8, 1.21.9, 1.21.10, 1.21.11 |

**Experimental:** Paper 26.4.1 beta started and passed the bridge checks, but SVC 2.6.28 used its Spigot compatibility fallback. Test voice with your clients first.

## Requirements

- **Java:** use Java 21 for the listed 1.x versions and Java 25 for 26.x. The bridge needs Java 21 even on older servers.
- **Paper, Purpur and Spigot:** use the Bukkit SVC plugin (tested with 2.6.28). The bridge uses the standard Bukkit scheduler. Other Bukkit forks are unverified; Folia is unsupported.
- **Fabric:** add [Fabric API](https://modrinth.com/mod/fabric-api) for your game version. Tests used Loader 0.16.14 through Minecraft 1.21.8 and Loader 0.18.4 for 1.21.9–1.21.11.
- **NeoForge:** use the corresponding NeoForge version for the exact Minecraft release. For 1.21 use 21.0.167. Fabric and NeoForge require SVC with voicechat API 2.6.x.
- **Fluxer voice:** Linux x86-64 and LiveKit. [Self-hosted setup](https://jammersmurph.github.io/svc-vc/self-hosted.html).

Some SVC files cover more than one Minecraft version. For **1.20 Fabric**, tests used the 1.20.1 builds of SVC 2.6.28 and Fabric API 0.92.13. For **1.21.7**, use the 1.21.8 SVC 2.6.28 build for your loader. These builds explicitly include the earlier game version in their metadata. On **1.21.9**, tests used SVC 2.6.4.

## Check your installation

Start the server and look for `Registering events for 'svcvclink'`, `SVC group persistence adapter verified` and `SVC virtual-member packet adapter verified`. Run `/svcvc discord status` and `/svcvc fluxer status`. New installations start with both providers disabled. The private file is `config/svcvclink.json` in the server directory on all platforms.

The table records startup, SVC adapter, configuration, command, reload and shutdown checks. These checks do not establish end-to-end voice quality on every combination. Follow the [in-game test](TESTING.md#dedicated-server-test) before switching a live server.
