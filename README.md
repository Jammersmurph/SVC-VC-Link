# <img src="minecraft/src/main/resources/svcvc.png" alt="" width="56" height="56"> SVC-VC Link

**Licence:** [PolyForm Shield 1.0.0](LICENCE.md) · [Required notice](NOTICE) · [Third-party software](THIRD-PARTY-NOTICES.md)

The license permits use, modification and redistribution for noncompeting purposes, subject to its terms. It is not an open-source license. See the full license for the scope of the noncompete and the exceptions.

Bridge **Simple Voice Chat** groups to **Discord**, **Fluxer**, or both. The mod runs on the Minecraft server. Players use their normal Simple Voice Chat clients, with native group entries, speaking indicators and per-person volume controls.

**Minecraft 1.21.1 / Java 21:** Install the same universal preview JAR on NeoForge or Fabric, alongside Simple Voice Chat for your loader. Fabric requires Fabric Loader 0.16.14 or newer and Fabric API. Both share `/svcvc` and `config/svcvclink.json`.

From `minecraft/`, run `gradle build`, then `gradle -p fabric build`, then `gradle verifyPackagedRuntime -Puniversal`. Distribute only the JAR in `minecraft/fabric/build/universal/`. The intermediate JARs in `build/libs/` are loader-specific.

| What you want | Where to start |
| --- | --- |
| Current development build | [Pre-release JARs](https://github.com/Jammersmurph/SVC-VC-Link/releases) · [Upgrade and unified configuration](docs/CONFIG.md) |
| Discord | [Illustrated setup](#discord-setup-walkthrough) · [Full guide](docs/SETUP.md) · [Permissions](docs/DISCORD-CONFIG.md) |
| Fluxer, including self-hosted | [Instance and bot setup](docs/FLUXER.md) · [Live testing](docs/TESTING.md) |
| Discord-only stable 0.1.0 | [Original release](https://github.com/Jammersmurph/SVC-VC-Link/releases/tag/v0.1.0) · [Matching setup guide](https://github.com/Jammersmurph/SVC-VC-Link/blob/67b1639/docs/SETUP.md) |

**Development preview:** Fluxer requires Linux x86-64 and LiveKit voice. Local gateway and media tests passed; live player-to-player Fluxer verification is pending. The stable Discord release predates Fluxer, private-channel policies and the unified config.

## How it works

Create an SVC group in Minecraft. The bridge creates a matching voice channel on each enabled provider and assigns one bot per Minecraft speaker from that provider’s [bot pool](docs/BOT-POOL.md). Human participants appear as `[Discord] Name` or `[Fluxer] Name` in SVC. Bots are excluded from inbound audio. Minecraft whispers stay out of the external calls.

Public groups use category permissions. Password-protected groups allow designated staff roles and bridge bots instead of copying a password. Administrators can bypass channel restrictions. Groups can stay open while external participants remain; temporary SVC groups are not restored across server restarts.

## Runtime and build

**In development after 0.1.0:** password-protected SVC groups create staff-only
Discord channels, with role IDs configurable in-game through
`/svcvc config privateRoles`. See the [configuration reference](docs/DISCORD-CONFIG.md#password-protected-groups--private-channels-development-after-010).
This is not included in the published 0.1.0 JAR yet.

- Java 21, Gradle 8.10.2; Linux x86-64 builds also require Go 1.26.8+ and GCC
- Minecraft 1.21.1
- NeoForge 21.1.x or Fabric Loader 0.16.14+ with Fabric API
- Simple Voice Chat API 2.6.x (server mod required)
- Group retention uses a server-side persistence accessor tested with Simple Voice Chat 2.6.27; no companion client mod is required.
- JDA 6.7.0, packaged with NeoForge Jar-in-Jar
- libdave-jvm 0.2.0 JNI adapter and platform native libraries for Discord's required DAVE encryption

Build from the repository's Minecraft project:

```bash
cd minecraft
gradle build
```

This produces the NeoForge base JAR. Follow the universal build steps above for distribution.
The build also checks the packaged runtime and loads its native libraries;
see [packaging and server verification](docs/PACKAGING.md).

## In-game configuration

Most configuration can be managed directly in Minecraft by an operator
(permission level 3), without editing files or restarting the server.

| Command | What it does |
| --- | --- |
| `/svcvc fluxer status` | Check Fluxer gateways and voice connections. |
| `/svcvc fluxer bot list` | Check Fluxer slots and retrieve invites. |
| `/svcvc fluxer bot invite <slot>` | Get a clickable invite on the configured instance. |
| `/svcvc fluxer bot remove <slot>` | Remove a local Fluxer slot. |
| `/svcvc fluxer config maxBots <1–30>` | Set active Fluxer capacity. |
| `/svcvc fluxer config enabled true` | Enable Fluxer independently of Discord. |
| `/svcvc fluxer reload` | Reload only Fluxer. |
| `/svcvc config show` | Show non-secret settings. |
| `/svcvc config enabled false` / `true` | Disable or enable Discord. |
| `/svcvc config guild <serverId>` | Set the Discord server. Disable the bridge first. |
| `/svcvc config category <categoryId>` | Set the voice-channel category. Disable the bridge first. |
| `/svcvc config maxBots <1–30>` | Set active Discord bot capacity. |
| `/svcvc config presenceActionBar false` | Hide action-bar text while keeping native indicators. |
| `/svcvc config presenceMessages false` | Hide external join/leave chat notices. |
| `/svcvc config presenceGroupList true` | Show external participants in SVC's native group list. |
| `/svcvc bot list` | Check configured bot slots and readiness, without revealing tokens. |
| `/svcvc bot invite <slot>` | Get a clickable invite for a configured bot. |
| `/svcvc bot remove <slot>` | Remove a bot from the configured pool. |
| `/svcvc reload` | Apply private JSON file edits and reconnect gateways. |
| `/svcvc status` | Check Discord status. |
| `/svcvc sync` | Repair Discord channel synchronization. |

Players can use `/svcvc participants` to see their group's external participants.
In the server console, omit the leading `/`.

For console-only token entry and self-hosted instance selection, see [Fluxer bot setup](docs/FLUXER.md).

**Security:** never enter bot tokens in Minecraft chat. Add them to the private
`config/svcvclink.json` file, then reload. Changing the Discord destination
requires cleaning up existing owned channels first; replacing the mod JAR still
requires a server restart.

## Discord setup walkthrough

### 1. Install on your Minecraft server

Stop your NeoForge or Fabric 1.21.1 server, back up its configuration, and place the development
JAR in `mods/` alongside Simple Voice Chat. Start the server once to generate
`config/svcvclink.json`. Players only need normal Simple Voice Chat.

### 2. Create a Discord application

Open the [Discord Developer Portal](https://discord.com/developers/applications),
choose **Create / New Application**, and name it something like **SVC Link 1**.
An application icon is optional.

![Discord application General Information page with the SVC Link 1 name and icon](https://raw.githubusercontent.com/Jammersmurph/CreateVC-Assets/main/svc-vc-link/setup/02-application-details.png)

### 3. Open the Bot page

Select **Bot** in the sidebar. If Discord offers an **Add Bot** button, use it.

![Discord Developer Portal sidebar with Bot selected](https://raw.githubusercontent.com/Jammersmurph/CreateVC-Assets/main/svc-vc-link/setup/03-bot-menu.png)

Set the bot's username and icon if you like. A banner is not required.

![Discord Bot settings showing the bot icon, username, and token section](https://raw.githubusercontent.com/Jammersmurph/CreateVC-Assets/main/svc-vc-link/setup/04-bot-profile.png)

### 4. Copy the bot token privately

Under **Token**, use **Reset Token** if needed, then copy the token somewhere
private. Resetting it invalidates the previous token.

![Reset Token button in Discord bot settings; no token is displayed](https://raw.githubusercontent.com/Jammersmurph/CreateVC-Assets/main/svc-vc-link/setup/05-reset-token.png)

**Treat tokens like passwords.** Never put them in Minecraft chat, screenshots,
GitHub, or support messages. Server panels may also log console commands, so
enter tokens in the private configuration file instead.

### 5. Enable Server Members Intent

On the same Bot page, scroll to **Privileged Gateway Intents**, enable
**Server Members Intent**, and save. **Do this for every bot.** Missing this step
causes `4014 DISALLOWED_INTENTS` and blocks automatic synchronization.

![Server Members Intent enabled in Discord bot settings](https://raw.githubusercontent.com/Jammersmurph/CreateVC-Assets/main/svc-vc-link/setup/06-server-members-intent.png)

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

![Example pool of eight Discord applications named SVC Link 1 through SVC Link 8](https://raw.githubusercontent.com/Jammersmurph/CreateVC-Assets/main/svc-vc-link/setup/01-bot-pool.png)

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

For unprotected groups, human Discord channel access inherits from the configured category. Bot identity overrides are managed automatically. Never manually add channel mappings for channels the mod does not own. SVC group passwords are never copied into Discord or stored by this mod.

## Project layout

- `minecraft/` — shared Java 21 bridge and NeoForge base build.
- `minecraft/fabric/` — Fabric entry point, remapping and universal packaging.
- `discord/` — retained TypeScript protocol/experimental harness; not required for production runtime.
- `protocol/` — shared protocol definitions.
- `docs/` — architecture and operational documentation.

## Development

[Architecture](docs/ARCHITECTURE.md) · [Packaging](docs/PACKAGING.md) · [Testing](docs/TESTING.md) · [Historical stable notes](docs/RELEASE-0.1.0.md)
