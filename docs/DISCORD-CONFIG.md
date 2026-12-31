# Discord configuration

For a beginner walkthrough, start with the [step-by-step setup guide](SETUP.md).

The bridge creates `config/svcvclink.json` in the server directory on first startup, including on Paper, Purpur and Spigot. This example shows only the `discord` section. Keep `fluxer` and `presence` alongside it.

```json
{
  "enabled": false,
  "maxIdentities": 30,
  "guildId": "YOUR_DISCORD_SERVER_ID",
  "categoryId": "YOUR_DISCORD_CATEGORY_ID",
  "botTokens": [
    "FIRST_BOT_TOKEN",
    "SECOND_BOT_TOKEN"
  ],
  "privateGroupRoleIds": [],
  "channelMappings": {}
}
```

## What you configure

- `guildId`: Discord server where the bridge operates.
- `categoryId`: category in that server where SVC group voice channels are created.
- `botTokens`: ordered list of distinct bot tokens. Only the first `maxIdentities` entries can connect.
- `maxIdentities`: active bot limit. Leave it at 30 unless you run a large server with a large community.
- `privateGroupRoleIds`: staff roles allowed to see, join and speak in channels for password-protected SVC groups (up to 30 roles).
- `channelMappings`: internal ownership state maintained by the mod. Do not edit it manually; it records which generated Discord channel belongs to each SVC group so cleanup is safe.

You do **not** configure player UUIDs, Discord member IDs, or channel member lists. The mod derives active players and their SVC groups from live Simple Voice Chat events, leases bot identities to those players, and derives each generated channel's bot permissions from those current assignments. Unprotected groups use the configured category's human permissions; protected groups use the staff-only policy below. Group join, leave, disconnect, and voice-server-stop events automatically trigger reconciliation. There is no `playerLinks` or `channelMembers` configuration.

The mod attempts owner-only file permissions on POSIX systems. Never commit this file, share real tokens, or put tokens in logs. After editing Discord settings, run `/svcvc discord reload` as an operator (permission level 3).

## Bot setup commands

- **Operators and server console:** `/svcvc discord bot add <token>` validates the token with Discord,
  saves it without changing the guild/category/channel mappings, restarts the
  gateways, and prints an invite link. Invalid tokens are not saved. This command
  can appear in command history and logs. Prefer the private file for sensitive credentials.
- **Operators (level 3):** `/svcvc discord bot list` lists one-based slots and gateway
  readiness without displaying tokens.
- `/svcvc discord bot invite <slot>` validates an existing token and returns a clickable
  invite URL, preselecting the configured guild. No token is included in the URL.
- `/svcvc discord bot remove <slot>` removes a configured token and restarts Discord gateways.
  Later slots are renumbered. This does not kick the bot from Discord.

**Security:** Minecraft clients, server plugins and AMP may retain commands in logs
or history even though the bridge never echoes the token. Editing the owner-only
JSON file remains the safer option. Never post tokens or screenshots of commands in chat.

A Discord administrator still has to open and approve each invite; the mod
cannot automatically add accounts to a Discord guild. Enable **Server Members
Intent** for each bot in the Developer Portal, approve the requested channel
permissions, then run `/svcvc discord reload` after inviting. Discord must be enabled
and the guild/category configured as described below.

## In-game settings (operators, level 3)

- `/svcvc discord config show` displays non-secret settings only.
- `/svcvc discord config enabled false` disables Discord and disconnects its gateways.
- `/svcvc discord config guild <server-id>` saves the guild; changing guild clears the
  old category so it cannot accidentally target the wrong server.
- `/svcvc discord config category <category-id>` selects where new group channels go.
- `/svcvc discord config maxBots <count>` saves the active bot limit (positive integer).
- `/svcvc discord config enabled true` saves the enabled state and restarts Discord gateways.

Disable the bridge before editing its destination. Destination changes are
blocked while owned channel mappings remain: clean up groups in the old
destination first, rather than orphaning channels or silently changing access.
JSON edits preserve tokens and internal ownership mappings; enabled/capacity
changes are saved in the same private JSON file. Settings and bot
pool changes take effect without a Minecraft restart.

## Discord setup

1. Create a dedicated test Discord server and a category for generated voice channels.
2. Enable the Server Members Intent for each bot application in the Discord Developer Portal.
3. Invite the bot accounts to the test server.
4. Grant the channel-management bot **Manage Channels**, **Manage Permissions**, and **View Channels**. Bot identities also need voice **Connect/Speak** and **Change Nickname**. Approve a fresh `/svcvc discord bot invite <slot>` link if an existing bot lacks the nickname permission.
5. Configure the category permissions for the Discord members who should be able to join generated channels. The mod inherits human visibility/connect permissions from this category and adds explicit access for its bot identities.
6. Copy the server ID and category ID with Discord Developer Mode enabled into the JSON configuration.
7. Run `/svcvc discord config enabled true` to save the enabled setting and start Discord.

## Password-protected groups → private channels

The mod reads only SVC's `hasPassword()` flag. It never reads, copies, stores, or
checks the password itself, and does not implement a Discord password system.

- **Unprotected group:** human permissions are copied from the parent category.
- **Password-protected group:** `@everyone` is denied View Channel and Connect.
  Only configured staff roles and bridge bots get explicit View/Connect/Speak access.
  Discord administrators bypass channel restrictions as usual.
- **No configured roles:** protected channels are administrators-and-bots only.

Enable Discord Developer Mode, right-click a staff role in Server Settings → Roles,
and copy its role ID. Operators (permission level 3) can configure access in-game:

```text
/svcvc discord config privateRoles list
/svcvc discord config privateRoles add 123456789012345678
/svcvc discord config privateRoles remove 123456789012345678
/svcvc discord config privateRoles clear
```

Changes save immediately and request automatic channel reconciliation, without
restarting Minecraft or reconnecting bot gateways. The bridge must be enabled
and its active bots ready. Use `/svcvc discord sync` to retry failed Discord operations.
The role list also appears in `/svcvc discord config show`.

Alternatively, edit `privateGroupRoleIds` in the private JSON file and run
`/svcvc discord reload`. Old configuration files without this field default to an empty
list. `@everyone`, malformed IDs, duplicates in the JSON, and lists over 30 roles
are rejected. Missing/deleted Discord roles receive no access and produce a warning.
Changing Discord guild clears staff role IDs because roles belong to one guild.

The channel policy is applied in the original creation request, not after creating
a public channel. Existing owned channels are reconciled too, including retained
Discord-only groups. The mod replaces their permission overrides: manage human
access through the parent category for public groups and this role list for private
groups, **not manual overrides on generated channels**. Broad category role/member
allows are not copied to private groups, since those could defeat an `@everyone` deny.
Updates require Discord API success; check sync results before relying on a migration
of existing channels. Removing access does not forcibly disconnect existing listeners.

## Current functionality

- JDA gateway sessions start from the token pool.
- `/svcvc discord status` reports gateway readiness and group/identity counts.
- `/svcvc discord participants groups` reports observed SVC groups.
- `/svcvc discord sync` manually reconciles private Discord channels against the live Minecraft group-to-bot assignment snapshot.
- Channel mappings are persisted so the mod can recover ownership and delete only channels it created.
- On existing channels, permissions are reconciled from the currently assigned bot identities; no human Discord account linking or persisted member list is needed.
- Bot gateway startup waits for each configured session to become ready before automatic provisioning begins. Discord voice sessions use JDA 6 with DAVE encryption through the Java 21-compatible libdave-jvm JNI implementation. Membership changes received during an in-flight sync are reconciled again afterward.
- After a group channel is reconciled, each assigned bot identity connects to that Discord voice channel. The bot's send handler receives that Minecraft player's pre-encoded Opus microphone frames through a bounded queue. Frames are dropped under sustained congestion rather than blocking the Minecraft voice thread.
- `/svcvc discord status` includes the number of bot accounts currently connected to Discord voice.
- Channel names follow SVC group names. A leased bot temporarily adopts its
  player's username as a guild-local nickname while in voice, then restores its
  original nickname on release/disconnect. Its account username/avatar are unchanged.
- Human Discord speech is downmixed, encoded and sent only to the matching SVC
  group. Bot-originated audio is excluded to prevent feedback.
- Human Discord occupants keep their channel and SVC group open when Minecraft
  members leave. Bots alone do not count. Retention does not recreate groups
  across a Minecraft restart.

Two-way audio, matching group names, player nicknames and Discord-only group
retention have passed real-server tests, as have native SVC group-list entries
for human Discord participants. The per-person audio routing used for native
speaking rings has also passed live client testing. Custom avatars remain
ongoing work. Use a disposable guild for initial setup and permission testing.

## Build and restart expectations

A change to the mod JAR requires restarting the Minecraft server. Apply Discord token changes with `/svcvc discord reload`.

## Server-only Discord presence

Players in an SVC group can run `/svcvc discord participants` without operator
permission. It lists human Discord participants in **their own group's** mapped
voice channel, including recent speakers. There is no command argument for
viewing another group's roster. All administrative commands remain level 3.

The server also sends group-local chat notices when Discord humans join/leave,
and refreshes an action-bar roster/speaking indicator once per second. Bots are
excluded. Names are sanitized before display; unavailable gateways are reported
as unavailable rather than treated as everyone leaving. Speaking indicators
expire after one second without audible speech.

Operators can toggle these Discord settings without a restart:

```text
/svcvc discord participants settings messages false
/svcvc discord participants settings actionBar false
/svcvc discord participants settings groupList true
```

These overrides are saved in `presence.discord`. The top-level `presence` flags provide defaults for both platforms.
Disable the action bar if another mod uses the same display area.

The native-list adapter sends SVC's existing player-state packets
to members of the matching group. Human Discord participants appear as
`[Discord] Name` with a default Minecraft head in the normal SVC group list.
They are client-only voice-chat entries, not Minecraft players: no entities,
tab-list entries, player slots, or additional client mods are involved. Names
are removed when users leave or a Minecraft recipient changes group. Only the
recipient's own group roster is sent, and synthetic IDs cannot overwrite online
Minecraft player IDs.

This adapter targets the SVC 2.6.27 protocol and has passed a live client test.
The earlier Beta 1 mixes inbound audio by group. Version 0.1.0 instead routes
each human Discord speaker through a separate audio
stream with the same UUID as their native entry, enabling native speaking rings
and per-person volume controls. Silent PCM is not continuously forwarded, and
streams are released when participants or recipient groups leave. This audio
routing has passed live client testing. Text presence remains an optional fallback.
