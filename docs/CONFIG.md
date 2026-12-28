# SVC-VC Link configuration and upgrades

Stop the server, back up `config/`, and replace the old bridge JAR with one universal SVC-VC Link JAR. Install it in `plugins/` on Paper, Purpur or Spigot, or `mods/` on Fabric or NeoForge. Use the [matching Simple Voice Chat build](COMPATIBILITY.md). Do not load both versions. Update any server scripts that match the previous ID or JAR name.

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
    "_comment": "Leave maxIdentities at 30 unless you run a large server with a large community. Each active bot uses a separate connection.",
    "maxIdentities": 30,
    "guildId": "", "categoryId": "", "botTokens": [],
    "privateGroupRoleIds": [], "channelMappings": {}
  },
  "fluxer": {
    "enabled": false,
    "_comment": "Leave maxIdentities at 30 unless you run a large server with a large community. Each active bot uses a separate connection.",
    "maxIdentities": 30, "instance": "https://fluxer.com",
    "apiUrl": "", "gatewayUrl": "",
    "guildId": "", "categoryId": "", "botTokens": [],
    "privateGroupRoleIds": [], "channelMappings": {}, "owner": ""
  }
}
```

Follow [Discord setup](SETUP.md) or [Fluxer setup](FLUXER.md) for credentials and permissions. The mod manages `channelMappings` and `owner`. Use separate bots and role IDs for each provider. Enabling both sends Minecraft group speech to both destinations.

## Active bot limits

`discord.maxIdentities` and `fluxer.maxIdentities` each default to **30**. Leave them at 30 unless you run a large server with a large community. Eight tokens start at most eight bots. With 40 tokens and the default limit, the first 30 are active and the other ten stay saved. Upgrading preserves existing limits.

In 0.2.2 and later, each limit accepts a positive integer above or below 30. Use `/svcvc discord config maxBots <count>` for Discord or `/svcvc fluxer config maxBots <count>` for Fluxer. The `_comment` fields are guidance only.

## Platform commands (0.2.2+)

Operators can use the same commands for either platform. On Bukkit-compatible servers, grant `svcvclink.admin` to delegate operator commands. Players can use `/svcvc participants` without it. Omit `/` in the server console.

| Task | Discord | Fluxer |
| --- | --- | --- |
| Show non-secret settings | `/svcvc discord config show` | `/svcvc fluxer config show` |
| Enable the platform | `/svcvc discord config enabled true` | `/svcvc fluxer config enabled true` |
| List bot slots | `/svcvc discord bot list` | `/svcvc fluxer bot list` |
| List staff roles | `/svcvc discord config privateRoles list` | `/svcvc fluxer config privateRoles list` |
| Check connections | `/svcvc discord status` | `/svcvc fluxer status` |
| Refresh managed channels | `/svcvc discord sync` | `/svcvc fluxer sync` |
| Reload one platform | `/svcvc discord reload` | `/svcvc fluxer reload` |

`/svcvc reload` reloads both platforms. Presence settings, `/svcvc groups` and `/svcvc participants` are shared. Adding tokens and setting a Fluxer instance are console-only.

Older Discord commands (`/svcvc config`, `/svcvc bot`, `/svcvc status`, `/svcvc sync`) still work, as does the `/svcdvc` alias.
