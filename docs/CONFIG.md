# SVC-VC Link configuration and upgrades

Stop the server, back up `config/`, and replace the old bridge JAR with [one matching JAR](COMPATIBILITY.md). Use `plugins/` on Paper, Purpur, Spigot or Folia, or `mods/` on Fabric, NeoForge or Forge. Keep Simple Voice Chat installed. Update any server scripts that match the previous ID or JAR name.

On first start, **leave `config/svcvclink.json` absent**. The mod imports these files from `config/` when present:

| Original file | New location |
| --- | --- |
| `svcdvclink-discord.json` | `discord`, including tokens, private roles and owned channel IDs |
| `svcdvclink-fluxer.json` | `fluxer`, including custom endpoints and owned channel IDs |
| `svcdvclink-server.toml` | `discord.enabled`, `discord.maxIdentities`, and shared `presence` |

The original files remain on disk for rollback. After migration edit **only** `config/svcvclink.json`. Keep all copies private. Never paste tokens into player chat or include this file in a modpack. If rolling back, first empty managed channels so the old mappings do not refer to stale channels.

## Fresh installation

Both providers start disabled. This example shows the structure; do not replace an existing file with it.

```json
{
  "presence": {"messages": true, "actionBar": true, "groupList": true},
  "discord": {
    "enabled": false,
    "_comment": "Leave maxIdentities at 20 unless you run a large server with a large community. Each active bot uses a separate connection.",
    "maxIdentities": 20,
    "guildId": "", "categoryId": "", "botTokens": [],
    "privateGroupRoleIds": [], "channelMappings": {}
  },
  "fluxer": {
    "enabled": false,
    "_comment": "Leave maxIdentities at 20 unless you run a large server with a large community. Each active bot uses a separate connection.",
    "maxIdentities": 20, "instance": "https://fluxer.com",
    "apiUrl": "", "gatewayUrl": "",
    "guildId": "", "categoryId": "", "botTokens": [],
    "privateGroupRoleIds": [], "channelMappings": {}, "owner": ""
  }
}
```

Follow [Discord setup](SETUP.md) or [Fluxer setup](FLUXER.md) for credentials and permissions. The mod manages `channelMappings` and `owner`. Use separate bots and role IDs for each provider. Enabling both sends Minecraft group speech to both destinations.

## Active bot limits

`discord.maxIdentities` and `fluxer.maxIdentities` each default to **20**. Leave them at 20 unless you run a large server with a large community. Eight tokens start at most eight bots. With 40 tokens and the default limit, the first 20 are active and the other twenty stay saved. Upgrading preserves existing limits.

In 0.2.2 and later, each limit accepts a positive integer above or below 20. Use `/svcvc discord config maxBots <count>` for Discord or `/svcvc fluxer config maxBots <count>` for Fluxer. The `_comment` fields are guidance only.

## Platform commands (0.2.2+)

### Player commands (0.3.0 preview)

Run `/vc` or `/vc help` for usage. Group commands use Simple Voice Chat’s own groups.

| Command | Purpose |
|---|---|
| `/vc group list` | Show visible groups and their numeric IDs for this server run. |
| `/vc group create <name> [password] [normal\|open\|isolated] [persistent]` | Create and join a group. Defaults: no password, normal, temporary. |
| `/vc group join <id> [password]` | Join a listed group. Leave the current group first. |
| `/vc group info` | Show the current group and its Minecraft members. |
| `/vc group leave` | Leave the current group. |
| `/vc group remove <id>` | The creator or an OP can remove an empty persistent group. Other plugins’ groups require an OP. |
| `/vc <discord\|fluxer> participants` | List callers in your group on that platform. |
| `/vc <discord\|fluxer> start <userId>` | Start a personal microphone and headphones for a player without the client mod. |
| `/vc <discord\|fluxer> status` | Show your session and channel name. |
| `/vc <discord\|fluxer> stop` | End the personal session and leave the group. |
| `/vc whisper` or `/vc togglewhisper` | Toggle whispering for the personal microphone. |

Example: `/vc group create "Build crew" "" isolated true`. Quote names or passwords containing spaces. `""` skips the password. **Minecraft command history and server logs may retain passwords.** The bridge checks protected joins against SVC in memory and never sends the password to either platform. If verification is unavailable, use the SVC client. Persistent groups survive their last member leaving; this does not provide storage across server restarts.

For proximity voice without the client mod, use `/vc discord start <your Discord user ID>` or `/vc fluxer start <your Fluxer user ID>`. Use your own numeric account ID. Join the named channel within one minute of the prompt. The selected account can hear and speak as your player; platform administrators can override channel permissions. Repeat `start` without the ID to restart an active session. Only one personal microphone can control a Minecraft player at a time. Each session uses one existing bot slot on its selected platform. Stop it before switching platforms.

### Operator commands

All `/svcvc` commands, including participant lists, require operator access (level 3+ on modded servers, OP on Bukkit-compatible servers). Granting `svcvclink.admin` alone does not authorize a non-OP. Omit `/` in the server console.

| Task | Discord | Fluxer |
| --- | --- | --- |
| Show non-secret settings | `/svcvc discord config show` | `/svcvc fluxer config show` |
| Enable the platform | `/svcvc discord config enabled true` | `/svcvc fluxer config enabled true` |
| List bot slots | `/svcvc discord bot list` | `/svcvc fluxer bot list` |
| List staff roles | `/svcvc discord config privateRoles list` | `/svcvc fluxer config privateRoles list` |
| Check connections | `/svcvc discord status` | `/svcvc fluxer status` |
| Refresh managed channels | `/svcvc discord sync` | `/svcvc fluxer sync` |
| Reload one platform | `/svcvc discord reload` | `/svcvc fluxer reload` |

Each platform has its own reload command. Setting a Fluxer instance remains console-only.

### Participants

| Task | Discord | Fluxer |
| --- | --- | --- |
| List callers in your SVC group | `/svcvc discord participants` | `/svcvc fluxer participants` |
| Count callers by group (operator) | `/svcvc discord participants groups` | `/svcvc fluxer participants groups` |
| Show display settings (operator) | `/svcvc discord participants settings` | `/svcvc fluxer participants settings` |

Append `messages`, `actionBar` or `groupList` and `true` or `false` to the settings command. For example, `/svcvc fluxer participants settings actionBar false` hides Fluxer’s action bar text while leaving Discord unchanged. Each platform inherits the existing `presence` defaults until you save its own settings under `presence.fluxer` or `presence.discord`.

In-game operators (level 3+, or OP on Bukkit) and the local server console can add bots:

```
/svcvc discord bot add <token>
/svcvc fluxer bot add <token>
```

Omit `/` in the console. The bridge validates the token and replies with the slot and invite. Client command history, server logs, other plugins and hosting panels may retain the full command. Use the private configuration file to avoid that exposure.
