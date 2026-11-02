# Discord bot tokens — Minecraft-first configuration

After the NeoForge mod starts for the first time, it creates:

`config/svcdvclink-discord.json`

Example:

```json
{
  "guildId": "YOUR_DISCORD_SERVER_ID",
  "categoryId": "YOUR_DISCORD_CATEGORY_ID",
  "botTokens": [
    "FIRST_BOT_TOKEN",
    "SECOND_BOT_TOKEN",
    "THIRD_BOT_TOKEN"
  ],
  "channelMappings": {},
  "playerLinks": {
    "MINECRAFT_PLAYER_UUID": "DISCORD_USER_ID"
  }
}
```

You may add as many token entries as needed. The file has **no arbitrary token-list length limit**. The number of simultaneously active bot identities is a separate operational limit (currently up to 30). Extra configured tokens are reserved for future capacity or rotation and are not guaranteed to be used.

The mod creates this file locally and attempts owner-only file permissions on POSIX systems. It does not synchronize this file to Minecraft clients.

**Important:** Never commit this file or real tokens to GitHub, paste them into chat, or put them in publicly accessible logs. On a shared host, protect the Minecraft server account and filesystem. After editing, run `/svcdvc reload` as an operator (permission level 3). The command restarts Discord gateways without restarting Minecraft.

**Current implementation status:** The mod starts JDA gateway clients and provides experimental manual private-channel synchronization. Individual voice bot connections, audio bridging, avatar/profile updates, automatic group-event synchronization, and in-game Discord participant display are not implemented yet.

## Enabling the experimental gateway

The mod now includes an **experimental JDA gateway manager**. Once the new build is verified, set `enabled = true` in the NeoForge server configuration (`svcdvclink-server.toml` under the world's `serverconfig` folder), and place your test tokens in `config/svcdvclink-discord.json`. Restart Minecraft. The manager will attempt up to `maxIdentities` gateway connections. JDA is packaged inside the mod JAR using NeoForge Jar-in-Jar; you do not need to install JDA separately.

This is **not yet a working voice bridge**: group observation and experimental manual Discord channel provisioning are implemented, but individual voice bot connections, per-guild avatar changes and audio routing are not. Start with one test bot and a disposable guild.

The gateway manager reports the number of JDA instances it initialized; that number is **not** proof the Discord sessions authenticated or became ready. Check Discord-side readiness during later integration testing.

## Live admin commands

- `/svcdvc reload` — re-read the JSON secrets file and restart gateway sessions; malformed JSON retains the existing sessions.
- `/svcdvc status` — show gateway initialization/readiness, guild visibility, and tracked group/identity counts.
- `/svcdvc groups` — list observed SVC groups and their member counts and privacy metadata (operator-only).
- `/svcdvc sync` — manually create/remove private Discord voice channels for linked active group members.

Commands require operator permission level 3. A core mod JAR update still requires a Minecraft restart; these commands only reload configuration and Discord gateway sessions. The existing NeoForge `enabled` server config must be enabled for bot connections.


`playerLinks` is an explicit mapping from Minecraft UUIDs to Discord user IDs. UUIDs must be valid and Discord IDs must be numeric snowflakes. A Discord account may only be linked to one Minecraft account. This is currently an administrator-managed mapping, not a self-service verified account-link flow; do not populate it based solely on a player's claim.


`channelMappings` is maintained by the mod once channel provisioning is wired: it stores SVC group UUIDs against Discord voice-channel IDs so the mod can recover ownership and clean up only channels it created. Do not manually point this map at channels you do not want the mod to manage. The map is persisted atomically while preserving bot tokens and account links.

## Discord channel synchronization (experimental)

The server command `/svcdvc sync` performs an administrator-triggered reconciliation. It uses the first ready bot that can see `guildId` as the channel-management bot.

Before using it:
1. Enable the **Server Members Intent** (Guild Members privileged gateway intent) for the bot applications in the Discord Developer Portal. The mod requests this intent so it can resolve explicitly linked members before granting channel access.
2. Create a category in the target guild (for example, `Minecraft Voice Groups`) and copy its category ID with Developer Mode enabled in Discord.\n3. Invite at least one configured bot to the target guild with **Manage Channels**, **Manage Permissions**, and **View Channels**.\n4. Set both `guildId` and `categoryId` in the JSON config.
3. Add verified Minecraft UUID -> Discord user ID entries to `playerLinks`.
4. Ensure the server has completed SVC group detection before running the command.

The sync creates a private voice channel inside the configured `categoryId` only for groups with at least one explicitly linked Discord member. The category must belong to the configured `guildId`; synchronization refuses to run if it is missing or invalid. It resolves linked members through Discord REST before creating the channel rather than relying on the local member cache. It applies the @everyone visibility/connect deny as part of the channel-create request and grants access only to linked members. It deletes only channel IDs already present in `channelMappings` when their group no longer has linked active members. Unmapped Discord channels are never searched for or deleted.

This is currently **manual synchronization**, not automatic event-driven sync. Run `/svcdvc sync` after group or account-link changes. Results are written to the server log. Do not use production bot tokens until this experimental behavior has been tested in a separate Discord test guild.


### Keeping channel access in sync

Each manual `/svcdvc sync` now reconciles the member permission overrides on already-created channels, not just channel creation and deletion. When a Minecraft player leaves a group or their explicit `playerLinks` entry changes, their Discord member override is revoked on the next sync; newly linked group members are granted access.

The config stores `channelMembers` (Discord user IDs granted access per mod-owned channel) alongside `channelMappings`. This ownership record is used to remove only overrides previously granted by this mod. The bot requires **Manage Channels**, **Manage Permissions**, and **View Channel** access. All desired members are resolved through Discord REST before permission changes are submitted, so a failed lookup leaves the current permissions unchanged.


**Simple Voice Chat compatibility:** This build targets the 2.6.0+ API, whose NeoForge dependency mod ID is `voicechat_api`. Install a matching Simple Voice Chat 2.6.x NeoForge mod on the test server and clients. The mod metadata now declares this API dependency explicitly.
