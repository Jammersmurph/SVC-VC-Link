# SVC-DVC-Link

Minecraft-first bridge between **Simple Voice Chat** and Discord for Minecraft 1.21.1 / NeoForge 21.1.x.

## Current development status

The `dev` branch contains an experimental NeoForge mod foundation with:
- Simple Voice Chat group join/leave observation.
- Local Discord bot token and account-link configuration.
- JDA gateway startup and readiness diagnostics.
- Administrator-triggered private Discord voice-channel synchronization (`/svcdvc sync`).
- Persistent mappings for channels owned by the mod.
- Unit tests for identity leasing and channel lifecycle planning.

**Not implemented yet:** Discord voice connections for the individual player bots, bidirectional audio transport, automatic event-driven channel sync, profile/avatar updates, and Discord participants displayed in the Minecraft SVC UI. Channel synchronization is experimental and event-driven; `/svcdvc sync` is also available for manual repair. Test only in a disposable Discord guild.

## Runtime and build

- Java 21
- Minecraft 1.21.1
- NeoForge 21.1.256
- Simple Voice Chat API 2.6.x (server mod required)
- JDA 5.3.0, packaged with NeoForge Jar-in-Jar

Build from the repository's Minecraft project:

```bash
cd minecraft
gradle build
```

The mod artifact is produced under `minecraft/build/libs/`.

## First test plan

1. Use a disposable NeoForge 1.21.1 dedicated test server with a matching Simple Voice Chat server mod.
2. Install the built SVC-DVC-Link JAR.
3. Start once to generate `config/svcdvclink-discord.json`.
4. Configure one test bot token, the test guild ID, and the ID of the category where generated voice channels should live. Enable the bot's Server Members Intent in the Discord Developer Portal.
5. Grant the bot Manage Channels, Manage Permissions, and View Channels in the test guild.
6. Configure the NeoForge server option `enabled = true`, restart, and check `/svcdvc status`.
7. Add a verified Minecraft UUID -> Discord user ID mapping to `playerLinks`.
8. Join an SVC group with that Minecraft account and run `/svcdvc sync`.
9. Verify the channel is visible only to the linked Discord account and bot, then leave the group and run sync again to verify cleanup.

Do not use production Discord tokens or the live CreateVC guild during this first test.

## Configuration and security

The bot tokens live in `config/svcdvclink-discord.json` on the Minecraft server and must never be committed or sent to clients. The mod attempts owner-only POSIX file permissions. See [Discord configuration](docs/DISCORD-CONFIG.md).

Private channel access is granted only to explicit `playerLinks` entries. Never manually add channel mappings for channels the mod does not own. SVC group passwords are never copied into Discord or stored by this mod.

## Project layout

- `minecraft/` — Java 21 NeoForge mod.
- `discord/` — retained TypeScript protocol/experimental harness; not required for production runtime.
- `protocol/` — shared protocol definitions.
- `docs/` — architecture and operational documentation.
