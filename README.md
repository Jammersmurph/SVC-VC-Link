# SVC-DVC-Link

Minecraft-first bridge between **Simple Voice Chat** and Discord for Minecraft 1.21.1 / NeoForge 21.1.x.

**Latest stable:** [0.1.0](https://github.com/Jammersmurph/SVC-DVC-Link/releases/tag/v0.1.0).
Server-side installation only: Simple Voice Chat plus this mod. No separate
service or companion client mod is required.

**New here?** Follow the [step-by-step setup guide](docs/SETUP.md) to create your
Discord bots, connect the server, and expand your bot pool.

## Current release

Version 0.1.0 provides:
- Simple Voice Chat group join/leave observation.
- Local Discord bot token, guild and category configuration.
- JDA 6.7.0 gateway startup with DAVE voice encryption (Java 21-compatible JNI implementation).
- Automatic Discord voice-channel synchronization when SVC group membership changes, with `/svcdvc sync` retained for repair.
- Persistent mappings for channels owned by the mod.
- One Discord bot identity per online Minecraft player, with each bot joining its player's SVC group channel.
- Minecraft-to-Discord forwarding using existing Opus frames, plus human-only Discord-to-Minecraft audio.
- Matching group/channel names and temporary, guild-local player nicknames for leased bots.
- SVC and Discord group retention while human Discord participants remain in the call.
- Unit tests for identity leasing and channel lifecycle planning.
- Operator bot/configuration commands, including clickable Discord invite links.
- Human Discord participants shown as `[Discord] Name` entries in SVC's normal group list.
- Native speaking rings and individual volume controls through per-person Discord audio streams.
- Optional group-local chat/action-bar presence and `/svcdvc participants` for players.

**Verified on the test server:** creating an SVC group creates a Discord voice
channel, speech works in both directions, Discord channel names match SVC group
names, and bots adopt player nicknames after Change Nickname permission is granted.
Groups stay available in Minecraft after Minecraft members leave if a human
remains in Discord. Human Discord participants also appear in the normal SVC
group-member screen on an unmodified SVC client. Group creation is tracked
separately from joining an existing group, as required by the SVC API.

The native-speaking candidate has also passed live client testing.

**Limitations:** default heads only. Retention is for the current server session;
non-persistent SVC groups are not reconstructed across restarts. The tested
runtime is Linux x86-64 with SVC 2.6.27. See [release notes](docs/RELEASE-0.1.0.md)
for compatibility and installation details. The earlier [beta notes](docs/BETA.md)
describe Beta 1 only.

## Runtime and build

- Java 21
- Minecraft 1.21.1
- NeoForge 21.1.256
- Simple Voice Chat API 2.6.x (server mod required)
- Group retention uses a server-side persistence accessor tested with Simple Voice Chat 2.6.27; no companion client mod is required.
- JDA 6.7.0, packaged with NeoForge Jar-in-Jar
- libdave-jvm 0.2.0 JNI adapter and platform native libraries for Discord's required DAVE encryption

Build from the repository's Minecraft project:

```bash
cd minecraft
gradle build
```

The mod artifact is produced under `minecraft/build/libs/`.
The build also checks the packaged runtime and loads its native libraries;
see [packaging and server verification](docs/PACKAGING.md).

## First test plan

1. Use a disposable NeoForge 1.21.1 dedicated test server with a matching Simple Voice Chat server mod.
2. Install the built SVC-DVC-Link JAR.
3. Start once to generate `config/svcdvclink-discord.json`.
4. Configure one test bot token, the test guild ID, and the ID of the category where generated voice channels should live. Enable the bot's Server Members Intent in the Discord Developer Portal.
5. Grant the bot Manage Channels, Manage Permissions, View Channels and Change Nickname in the test guild, plus voice Connect/Speak.
6. Configure the NeoForge server option `enabled = true`, restart, and check `/svcdvc status`.
7. Join an SVC group with a Minecraft account. The mod should automatically create the corresponding Discord voice channel and connect that player's assigned bot identity.
8. Speak in Minecraft and verify that the player's bot transmits the audio in the corresponding Discord channel.
9. Move to another SVC group and verify that the bot moves to the corresponding Discord channel; leave the group and verify the bot disconnects and the unused channel is cleaned up.

Do not use production Discord tokens or the live CreateVC guild during this first test.

## Configuration and security

The bot tokens live in `config/svcdvclink-discord.json` on the Minecraft server and must never be committed or sent to clients. The mod attempts owner-only POSIX file permissions. See [Discord configuration](docs/DISCORD-CONFIG.md).

Human Discord channel access inherits from the configured category. Bot identity overrides are managed automatically. Never manually add channel mappings for channels the mod does not own. SVC group passwords are never copied into Discord or stored by this mod.

## Project layout

- `minecraft/` — Java 21 NeoForge mod.
- `discord/` — retained TypeScript protocol/experimental harness; not required for production runtime.
- `protocol/` — shared protocol definitions.
- `docs/` — architecture and operational documentation.
