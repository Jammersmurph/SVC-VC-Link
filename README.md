# SVC-VC Link

Minecraft-first bridge between **Simple Voice Chat** and Discord or Fluxer for Minecraft 1.21.1 / NeoForge 21.1.x.

**Development builds:** Use `config/svcvclink.json` for all three sections: `discord`, `fluxer`, and shared `presence`. Enable either provider or both. `/svcvc reload` reloads both; `/svcdvc` remains an alias. Discord bot and destination commands still target Discord.

On first start without a unified file, the mod imports `svcdvclink-discord.json`, `svcdvclink-fluxer.json` and `svcdvclink-server.toml` from `config/` when present. Keep the original files private for rollback. Only edit the new file after migration. Replace the old JAR rather than installing both; the internal mod ID stays `svcdvclink` for compatibility.

**Development preview:** [Fluxer setup](docs/FLUXER.md) for hosted and self-hosted instances on Linux x86-64. Requires a development build; not included in 0.1.0.

**Latest stable:** [0.1.0](https://github.com/Jammersmurph/SVC-DVC-Link/releases/tag/v0.1.0).
Server-side installation only: Simple Voice Chat plus this mod. No separate
service or companion client mod is required.

**Configure it in-game:** operators can manage most settings with `/svcvc`
commands—Discord server/category IDs, bot capacity, display options, bot invites,
and more. Changes apply without restarting Minecraft. Only bot tokens need
private handling; editing the server's secrets file is recommended.

**New here?** Follow the [step-by-step setup guide](docs/SETUP.md) to create your
Discord bots, connect the server, and expand your bot pool.

## Current release

Version 0.1.0 provides:
- Simple Voice Chat group join/leave observation.
- Local Discord bot token, guild and category configuration.
- JDA 6.7.0 gateway startup with DAVE voice encryption (Java 21-compatible JNI implementation).
- Automatic Discord voice-channel synchronization when SVC group membership changes, with `/svcvc sync` retained for repair.
- Persistent mappings for channels owned by the mod.
- One Discord bot identity per online Minecraft player, with each bot joining its player's SVC group channel.
- Minecraft-to-Discord forwarding using existing Opus frames, plus human-only Discord-to-Minecraft audio.
- Matching group/channel names and temporary, guild-local player nicknames for leased bots.
- SVC and Discord group retention while human Discord participants remain in the call.
- Unit tests for identity leasing and channel lifecycle planning.
- Operator bot/configuration commands, including clickable Discord invite links.
- Human Discord participants shown as `[Discord] Name` entries in SVC's normal group list.
- Native speaking rings and individual volume controls through per-person Discord audio streams.
- Optional group-local chat/action-bar presence and `/svcvc participants` for players.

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

**In development after 0.1.0:** password-protected SVC groups create staff-only
Discord channels, with role IDs configurable in-game through
`/svcvc config privateRoles`. See the [configuration reference](docs/DISCORD-CONFIG.md#password-protected-groups--private-channels-development-after-010).
This is not included in the published 0.1.0 JAR yet.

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

## In-game configuration

Most configuration can be managed directly in Minecraft by an operator
(permission level 3), without editing files or restarting the server.

| Command | What it does |
| --- | --- |
| `/svcvc config show` | Show non-secret settings. |
| `/svcvc config enabled false` / `true` | Disable or enable the bridge. |
| `/svcvc config guild <serverId>` | Set the Discord server. Disable the bridge first. |
| `/svcvc config category <categoryId>` | Set the voice-channel category. Disable the bridge first. |
| `/svcvc config maxBots <1–30>` | Set active bot capacity. |
| `/svcvc config presenceActionBar false` | Hide action-bar text while keeping native indicators. |
| `/svcvc config presenceMessages false` | Hide Discord join/leave chat notices. |
| `/svcvc config presenceGroupList true` | Show Discord participants in SVC's native group list. |
| `/svcvc bot list` | Check configured bot slots and readiness, without revealing tokens. |
| `/svcvc bot invite <slot>` | Get a clickable invite for a configured bot. |
| `/svcvc bot remove <slot>` | Remove a bot from the configured pool. |
| `/svcvc reload` | Apply private JSON file edits and reconnect gateways. |
| `/svcvc status` | Check bridge status. |
| `/svcvc sync` | Manually repair channel synchronization if needed. |

Players can use `/svcvc participants` to see their group's Discord participants.
In the server console, omit the leading `/`.

**Security:** never enter bot tokens in Minecraft chat. Add them to the private
`config/svcvclink.json` file, then reload. Changing the Discord destination
requires cleaning up existing owned channels first; replacing the mod JAR still
requires a server restart.

## Setup walkthrough

### 1. Install on your Minecraft server

Stop your NeoForge 1.21.1 server, back up its configuration, and place the release
JAR in `mods/` alongside Simple Voice Chat. Start the server once to generate
`config/svcvclink.json`. Players only need normal Simple Voice Chat.

### 2. Create a Discord application

Open the [Discord Developer Portal](https://discord.com/developers/applications),
choose **Create / New Application**, and name it something like **SVC Link 1**.
An application icon is optional.

![Discord application General Information page with the SVC Link 1 name and icon](https://raw.githubusercontent.com/Jammersmurph/CreateVC-Assets/main/svc-dvc-link/setup/02-application-details.png)

### 3. Open the Bot page

Select **Bot** in the sidebar. If Discord offers an **Add Bot** button, use it.

![Discord Developer Portal sidebar with Bot selected](https://raw.githubusercontent.com/Jammersmurph/CreateVC-Assets/main/svc-dvc-link/setup/03-bot-menu.png)

Set the bot's username and icon if you like. A banner is not required.

![Discord Bot settings showing the bot icon, username, and token section](https://raw.githubusercontent.com/Jammersmurph/CreateVC-Assets/main/svc-dvc-link/setup/04-bot-profile.png)

### 4. Copy the bot token privately

Under **Token**, use **Reset Token** if needed, then copy the token somewhere
private. Resetting it invalidates the previous token.

![Reset Token button in Discord bot settings; no token is displayed](https://raw.githubusercontent.com/Jammersmurph/CreateVC-Assets/main/svc-dvc-link/setup/05-reset-token.png)

**Treat tokens like passwords.** Never put them in Minecraft chat, screenshots,
GitHub, or support messages. Server panels may also log console commands, so
enter tokens in the private configuration file instead.

### 5. Enable Server Members Intent

On the same Bot page, scroll to **Privileged Gateway Intents**, enable
**Server Members Intent**, and save. **Do this for every bot.** Missing this step
causes `4014 DISALLOWED_INTENTS` and blocks automatic synchronization.

![Server Members Intent enabled in Discord bot settings](https://raw.githubusercontent.com/Jammersmurph/CreateVC-Assets/main/svc-dvc-link/setup/06-server-members-intent.png)

### 6. Configure and invite your bot

1. Create a Discord category for generated voice channels and set its human role permissions.
2. Enable Discord **User Settings → Advanced → Developer Mode**. Copy your server
   ID and the category ID using their right-click menus.
3. Run `/svcvc config enabled false`, then set the IDs in-game with
   `/svcvc config guild <serverId>` followed by `/svcvc config category <categoryId>`.
4. Add your token to `discord.botTokens` in the private `config/svcvclink.json` file.
   Preserve the other settings and `channelMappings`; the mod manages channel ownership.
5. Run `/svcvc bot invite 1`, open its link, and invite the bot to your Discord server.
6. Approve **View Channels**, **Manage Channels**, **Manage Permissions / Manage Roles**,
   **Connect**, **Speak**, and **Change Nickname**. Administrator is not required.

See the [full setup guide](docs/SETUP.md#4-save-the-ids-and-token) for the JSON example.

### 7. Enable and test

For a one-bot setup, run these as an operator:

```text
/svcvc config maxBots 1
/svcvc config enabled true
/svcvc bot list
/svcvc status
```

Wait for the bot to become ready. Create or join an SVC group in Minecraft:
a Discord voice channel with the group's name should appear automatically.
Join it with a human Discord account and test speech in both directions.
Open SVC's group screen to see Discord participants and native speaking indicators.

### 8. Expand when you need more capacity

**One bot represents one Minecraft player at a time, not one group.** Bots are
shared across groups and reassigned automatically. Human Discord participants
do not each need a bot.

![Example pool of eight Discord applications named SVC Link 1 through SVC Link 8](https://raw.githubusercontent.com/Jammersmurph/CreateVC-Assets/main/svc-dvc-link/setup/01-bot-pool.png)

**Create a bot → add it → invite it → repeat.** Each additional bot adds capacity
for one more simultaneous Minecraft player, whether in the same group or another group.

1. Repeat the Developer Portal steps above for a new bot, including **Server Members Intent**.
2. In the **Minecraft server console only**, run:

   ```text
   svcvc bot add <token>
   ```

   This validates and saves the token, assigns a slot, prints an invite link,
   and reloads the bot gateways. **Never run token commands in player chat.**
3. Open the printed invite and approve it. You can also retrieve it in-game with
   `/svcvc bot invite <slot>`—for example, `/svcvc bot invite 2` for the second bot.
4. Repeat for bot 3, bot 4, and so on. Increase `/svcvc config maxBots <count>`
   to match the pool you want active, then run `/svcvc reload` after approving invites.
5. Check `/svcvc bot list`: every active bot must be ready for automatic sync.

**Token safety:** console panels such as AMP may record command input. Editing
`botTokens` in the private JSON file and running `/svcvc reload` is the safer alternative.

You can start with one bot and expand up to 30. Configuration changes do not
require a Minecraft restart; replacing the mod JAR does.

## Configuration and security

The bot tokens live in `config/svcvclink.json` on the Minecraft server and must never be committed or sent to clients. The mod attempts owner-only POSIX file permissions. See [Discord configuration](docs/DISCORD-CONFIG.md).

Human Discord channel access inherits from the configured category. Bot identity overrides are managed automatically. Never manually add channel mappings for channels the mod does not own. SVC group passwords are never copied into Discord or stored by this mod.

## Project layout

- `minecraft/` — Java 21 NeoForge mod.
- `discord/` — retained TypeScript protocol/experimental harness; not required for production runtime.
- `protocol/` — shared protocol definitions.
- `docs/` — architecture and operational documentation.
