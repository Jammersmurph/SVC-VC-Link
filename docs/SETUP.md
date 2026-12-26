# SVC-VC Link — Discord setup

For development builds. See [Fluxer setup](FLUXER.md), [unified configuration](CONFIG.md), or [stable 0.1.0 instructions](https://github.com/Jammersmurph/SVC-VC-Link/blob/67b1639/docs/SETUP.md).

Connect your Minecraft Simple Voice Chat groups to Discord voice channels.
Speak in either game or Discord, see Discord participants in the normal SVC
group list, and use native speaking indicators and individual volume controls.

**Server-side only.** Players only need normal Simple Voice Chat. No account
linking, companion client mod, separate service, or bot code to write.

## Before you start

- Minecraft **1.21.1** and Java **21**, with either **NeoForge 21.1.x** or **Fabric Loader 0.16.14+** and [Fabric API](https://modrinth.com/mod/fabric-api).
- Use the same universal preview JAR on either server. Install Simple Voice Chat for the chosen loader. Remove older bridge JARs before starting; keep the configuration files for migration.
- Simple Voice Chat installed and working, including its UDP port configuration.
  The Discord bridge was tested with **SVC 2.6.27** and NeoForge **21.1.250** on Linux x86-64.
- Permission to manage your Discord server and invite bots.
- Access to your Minecraft server's files and operator commands.

## 1. Install the mod

1. Stop your Minecraft server and back up its configuration.
2. Put the SVC-VC Link JAR in the server's `mods/` folder alongside Simple Voice Chat.
   Remove any older SVC-VC Link JAR first.
3. Start the server. The mod creates `config/svcvclink.json`.

Do not distribute that JSON file with a modpack: it will contain private bot tokens.

## 2. Create your first Discord bot

1. Open the [Discord Developer Portal](https://discord.com/developers/applications).
2. Choose **Create** / **New Application** and name it something like **SVC Link 1**.
3. On **General Information**, optionally upload an application icon.
4. Open **Bot** in the sidebar. If Discord offers an **Add Bot** button, use it.
5. Optionally set the bot's username and icon. A banner is not required.
6. Under **Token**, use **Reset Token** if needed, then copy the token somewhere private.
   Resetting a token invalidates the previous one.
7. On the same Bot page, scroll to **Privileged Gateway Intents** and enable
   **Server Members Intent**. Save your changes.

**Repeat the intent step for every bot you create.** Without it, Discord rejects
the connection with `4014 DISALLOWED_INTENTS`, which blocks automatic sync.
Presence Intent and Message Content Intent are not required by this mod.

> Treat a bot token like a password. Never put it in Minecraft chat, screenshots,
> GitHub, Modrinth, or a support message. If exposed, reset it in the Developer Portal.

## 3. Choose where voice channels will appear

1. In Discord, create a category such as **Minecraft Voice**.
2. Set that category's permissions so the Discord roles you want can **View Channel**
   and **Connect**. Generated channels inherit human access from the category.
3. Open Discord **User Settings → Advanced → Developer Mode** and enable it.
4. Right-click your Discord server icon and choose **Copy Server ID**.
5. Right-click the new category and choose **Copy Category ID**.

Use the **category ID**, not the ID of a voice channel inside it.

## 4. Save the IDs and token

Keep the bridge disabled during initial setup:

```text
/svcvc config enabled false
```

Open `config/svcvclink.json` privately on the Minecraft server. For a
**new installation**, edit only the `discord` object in the generated file like this:

```json
{
  "guildId": "YOUR_DISCORD_SERVER_ID",
  "categoryId": "YOUR_DISCORD_CATEGORY_ID",
  "botTokens": [
    "YOUR_FIRST_BOT_TOKEN"
  ],
  "channelMappings": {}
}
```

Replace the placeholders, keep the quotation marks, and save the file.

- `guildId` means your Discord server ID.
- `categoryId` means the category for automatically created voice channels.
- `botTokens` is your pool of distinct bot accounts.
- `channelMappings` is managed by the mod. **Never clear or edit existing mappings.**

Editing the private file is preferable to entering tokens in a console: AMP and
other server panels may record console commands in logs or history.

## 5. Invite the bot

1. Run `/svcvc bot invite 1` as a Minecraft operator.
2. Open the generated invite link, select your Discord server, and authorize it.
3. Approve the requested permissions:
   - **View Channels**
   - **Manage Channels**
   - **Manage Permissions** (Discord may label this **Manage Roles**)
   - **Connect** and **Speak**
   - **Change Nickname**
4. Make sure category overrides do not block the bot's required access.

Use the mod's invite link rather than granting Administrator. Each bot needs its
own invite. Change Nickname lets the mod temporarily show the assigned Minecraft
player's name; it does not change the bot's account username or avatar.

## 6. Enable and test

For one bot, run:

```text
/svcvc config maxBots 1
/svcvc config enabled true
/svcvc bot list
/svcvc status
```

Wait for the bot to become ready, then:

1. Join Minecraft with Simple Voice Chat and create or join an SVC group.
2. A Discord voice channel should appear with the group's name.
3. Your assigned bot should join that channel.
4. Join the channel with a human Discord account and test speech in both directions.
5. Open SVC's group list: Discord users appear as **`[Discord] Name`**, with native
   speaking rings and individual volume controls.

After file edits or Developer Portal changes, use `/svcvc reload`. You do not
need a Minecraft restart for bot configuration changes. Replacing the mod JAR
does require a restart.

## 7. Expand the bot pool

**One bot represents one Minecraft player being bridged at a time—not one group.**
Bots are shared across groups and reassigned automatically as players join and leave.
Human Discord participants do not each need a bot.

| Bot pool | Simultaneous Minecraft players bridged |
| --- | --- |
| 1 bot | 1 player |
| 4 bots | 4 players, across their groups |
| 8 bots | 8 players, across their groups |
| Up to 30 bots | Up to 30 players |

To add capacity:

**Command shortcut:** repeat bot creation, then run `svcvc bot add <token>` in
the **Minecraft server console only**. It validates and saves the token, prints
the new slot's invite, and reloads gateways. Approve the invite, or retrieve it
in-game with `/svcvc bot invite <slot>`. Repeat for each additional bot, increase
`/svcvc config maxBots <count>` as needed, then `/svcvc reload` after inviting.
Never enter tokens in player chat. Console/panel history may retain them;
the private-file method below is safer.

1. Repeat step 2 for each new application. Names like **SVC Link 2**, **SVC Link 3**,
   and so on make the pool easier to manage.
2. Enable **Server Members Intent on every new bot**.
3. Append each distinct token to `botTokens`, separated by commas. Preserve the
   existing IDs and `channelMappings`.
4. Invite each bot with `/svcvc bot invite 2`, `/svcvc bot invite 3`, etc.
5. Set the active capacity to match your pool, for example `/svcvc config maxBots 8`.
6. Run `/svcvc reload`, then check `/svcvc bot list`.

The active pool is limited by both your token count and `maxBots`. Players beyond
that capacity wait for a free identity. Every bot in the active pool must be ready
before auto-sync proceeds. More bots are optional; start small and expand as needed.

## Optional display settings

Prefer the native group list without action-bar text? Run:

```text
/svcvc config presenceActionBar false
```

Other independent display toggles:

```text
/svcvc config presenceMessages false
/svcvc config presenceGroupList true
```

These control join/leave chat notices and native Discord roster entries respectively.
They do not disable the audio bridge. Players can also use `/svcvc participants`
to list the humans in their own group's Discord call.

## Troubleshooting

| Problem | What to check |
| --- | --- |
| Auto-sync stopped after adding bots | Check **every active bot** has Server Members Intent enabled. `4014 DISALLOWED_INTENTS` means an intent is not permitted. Run `/svcvc reload` after fixing it. |
| Bot does not become ready | Check its token, invite, and intent settings. Use `/svcvc bot list`; never share tokens when asking for help. |
| No Discord channel appears | Check bridge enabled state, guild/category IDs, bot readiness, category permissions, and that a player has joined an SVC group. |
| Some Minecraft players are not bridged | Add bot accounts or increase `maxBots`, up to 30. |
| Bot joins but does not use the player's name | Grant **Change Nickname**. |
| Discord humans cannot see or join the channel | Check the parent category's role permissions. |
| Voice does not work | First verify normal SVC works, then check Discord Connect/Speak permissions and `/svcvc status`. |

`/svcvc sync` is a repair command, not a normal requirement. If manual sync works
but automatic sync does not, check bot readiness first.

## Good to know

### Private groups (development feature, after 0.1.0)

Password-protected Minecraft groups create private Discord channels. No password
is copied to Discord: administrators and your configured staff roles can join.
Unprotected groups continue to use the parent category's permissions.

Copy a staff role's ID using Discord Developer Mode, then run:

```text
/svcvc config privateRoles add 123456789012345678
/svcvc config privateRoles list
```

Use `privateRoles remove <roleId>` to remove a role, or `privateRoles clear` to
allow only administrators and bridge bots. Changes request a sync without a restart.
Manage permissions through this list and the parent category: manual overrides
on generated channels are replaced during synchronization. See the configuration
reference below for details. This feature is not part of the published 0.1.0 JAR yet.

### Other notes

- Default Minecraft heads are used for Discord entries; custom avatars are not implemented.
- Groups stay open while human Discord participants remain. Bots alone do not keep them open.
- Retention is session-only: non-persistent SVC groups are not recreated after a server restart.
- SVC group passwords are not copied to Discord. Public groups use category permissions;
  private groups use the configured staff-role list in builds supporting the feature.
- Administrative commands require operator permission level 3. In the server console,
  omit the leading `/`.

For advanced settings, see the
[configuration reference](https://github.com/Jammersmurph/SVC-VC-Link/blob/dev/docs/DISCORD-CONFIG.md).
