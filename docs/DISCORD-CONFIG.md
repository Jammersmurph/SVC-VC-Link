# Discord configuration

The NeoForge mod creates `config/svcdvclink-discord.json` on first startup.

```json
{
  "guildId": "YOUR_DISCORD_SERVER_ID",
  "categoryId": "YOUR_DISCORD_CATEGORY_ID",
  "botTokens": [
    "FIRST_BOT_TOKEN",
    "SECOND_BOT_TOKEN"
  ],
  "channelMappings": {}
}
```

## What you configure

- `guildId`: Discord server where the bridge operates.
- `categoryId`: category in that server where SVC group voice channels are created.
- `botTokens`: bot account token pool. The current active identity capacity is controlled separately by the mod's `maxIdentities` setting (maximum 30).
- `channelMappings`: internal ownership state maintained by the mod. Do not edit it manually; it records which generated Discord channel belongs to each SVC group so cleanup is safe.

You do **not** configure player UUIDs, Discord member IDs, or channel member lists. The mod derives active players and their SVC groups from live Simple Voice Chat events, leases bot identities to those players, and derives each generated channel's bot permissions from those current assignments. Human Discord access inherits from the configured category; this lets actual Discord users join while the bridge bots represent Minecraft players. Group join, leave, disconnect, and voice-server-stop events automatically trigger reconciliation. There is no `playerLinks` or `channelMembers` configuration.

The mod attempts owner-only file permissions on POSIX systems. Never commit this file, share real tokens, or put tokens in logs. After editing, run `/svcdvc reload` as an operator (permission level 3); a Minecraft restart is not required for token changes.

## Discord setup

1. Create a dedicated test Discord server and a category for generated voice channels.
2. Enable the Server Members Intent for each bot application in the Discord Developer Portal.
3. Invite the bot accounts to the test server.
4. Grant the channel-management bot **Manage Channels**, **Manage Permissions**, and **View Channels**. Bot identities also need permission to view and connect to the generated voice channels.
5. Configure the category permissions for the Discord members who should be able to join generated channels. The mod inherits human visibility/connect permissions from this category and adds explicit access for its bot identities.
6. Copy the server ID and category ID with Discord Developer Mode enabled into the JSON configuration.
6. Set `enabled = true` in `svcdvclink-server.toml` under the world's `serverconfig` folder.

## Current experimental functionality

- JDA gateway sessions start from the token pool.
- `/svcdvc status` reports gateway readiness and group/identity counts.
- `/svcdvc groups` reports observed SVC groups.
- `/svcdvc sync` manually reconciles private Discord channels against the live Minecraft group-to-bot assignment snapshot.
- Channel mappings are persisted so the mod can recover ownership and delete only channels it created.
- On existing channels, permissions are reconciled from the currently assigned bot identities; no human Discord account linking or persisted member list is needed.
- Bot gateway startup waits for each configured session to become ready before automatic provisioning begins. Discord voice sessions use JDA 6 with DAVE encryption through the Java 21-compatible libdave-jvm JNI implementation. Membership changes received during an in-flight sync are reconciled again afterward.
- After a group channel is reconciled, each assigned bot identity connects to that Discord voice channel. The bot's send handler receives that Minecraft player's pre-encoded Opus microphone frames through a bounded queue. Frames are dropped under sustained congestion rather than blocking the Minecraft voice thread.
- `/svcdvc status` includes the number of bot accounts currently connected to Discord voice.

This is still **not a complete voice bridge**. Individual bot voice connections, audio transport in either direction, profile/avatar updates, and showing Discord participants in Minecraft are not implemented yet. Test only in a disposable Discord guild.

## Build and restart expectations

A change to the mod JAR requires restarting the Minecraft server. Editing the local JSON token/config file can be applied with `/svcdvc reload`.
