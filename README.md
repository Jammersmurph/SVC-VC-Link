# SVC-DVC-Link

Minecraft-first bridge between **Simple Voice Chat** and Discord for Minecraft 1.21.1 / NeoForge 21.1.x.

## Current development status

The `dev` branch contains an experimental NeoForge mod foundation with:
- Simple Voice Chat group join/leave observation.
- Local Discord bot token and account-link configuration.
- JDA 6.7.0 gateway startup with DAVE voice encryption (Java 21-compatible JNI implementation).
- Automatic Discord voice-channel synchronization when SVC group membership changes, with `/svcdvc sync` retained for repair.
- Persistent mappings for channels owned by the mod.
- One Discord bot identity per online Minecraft player, with each bot joining its player's SVC group channel.
- One-way Minecraft-to-Discord voice forwarding using the player's existing Opus frames and a bounded low-latency queue.
- Unit tests for identity leasing and channel lifecycle planning.
- Operator bot/configuration commands, including clickable Discord invite links.

**Verified on the test server:** creating an SVC group creates a Discord voice
channel, the assigned bot relays Minecraft speech to Discord, and leaving the
group removes the unused Discord channel. Group creation is tracked separately
from joining an existing group, as required by the SVC API.

**Not yet working/verified in this snapshot:** Discord-to-Minecraft audio,
player display names/avatars, matching group channel names, Discord-only group
retention, and Discord participants displayed in Minecraft. These are ongoing
work, not features of the verified one-way build. Test only in a disposable
Discord guild.

## Runtime and build

- Java 21
- Minecraft 1.21.1
- NeoForge 21.1.256
- Simple Voice Chat API 2.6.x (server mod required)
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
5. Grant the bot Manage Channels, Manage Permissions, and View Channels in the test guild.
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
