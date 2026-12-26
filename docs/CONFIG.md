# SVC-VC Link configuration and upgrades

Stop the server, back up `config/`, and replace the old bridge JAR with one universal SVC-VC Link preview JAR. NeoForge, Fabric and Simple Voice Chat use the ID `svcvclink`. Do not load both versions. Update any server scripts that match the previous ID or JAR name.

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
    "enabled": false, "maxIdentities": 30,
    "guildId": "", "categoryId": "", "botTokens": [],
    "privateGroupRoleIds": [], "channelMappings": {}
  },
  "fluxer": {
    "enabled": false, "maxIdentities": 30, "instance": "https://fluxer.com",
    "apiUrl": "", "gatewayUrl": "",
    "guildId": "", "categoryId": "", "botTokens": [],
    "privateGroupRoleIds": [], "channelMappings": {}, "owner": ""
  }
}
```

Follow [Discord setup](SETUP.md) or [Fluxer setup](FLUXER.md) for credentials and permissions. The mod manages `channelMappings` and `owner`. Use separate bots and role IDs for each provider. Enabling both sends Minecraft group speech to both destinations.

Use `/svcvc reload` to apply edits. `/svcvc status` reports Discord status and `/svcvc fluxer status` reports Fluxer status. `/svcvc config enabled` controls Discord only. The old `/svcdvc` command remains an alias. In the server console omit `/`.
