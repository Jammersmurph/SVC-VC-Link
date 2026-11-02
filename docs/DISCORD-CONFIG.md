# Discord bot tokens — Minecraft-first configuration

After the NeoForge mod starts for the first time, it creates:

`config/svcdvclink-discord.json`

Example:

```json
{
  "guildId": "YOUR_DISCORD_SERVER_ID",
  "botTokens": [
    "FIRST_BOT_TOKEN",
    "SECOND_BOT_TOKEN",
    "THIRD_BOT_TOKEN"
  ]
}
```

You may add as many token entries as needed. The file has **no arbitrary token-list length limit**. The number of simultaneously active bot identities is a separate operational limit (currently up to 30). Extra configured tokens are reserved for future capacity or rotation and are not guaranteed to be used.

The mod creates this file locally and attempts owner-only file permissions on POSIX systems. It does not synchronize this file to Minecraft clients.

**Important:** Never commit this file or real tokens to GitHub, paste them into chat, or put them in publicly accessible logs. On a shared host, protect the Minecraft server account and filesystem. Restart the server after editing; live reload is not implemented.

**Current implementation status:** Configuration file creation and validation only. Discord bot login, profile updates, voice connections, and audio bridging are not implemented yet. Adding tokens will not connect bots until those features are implemented.

## Enabling the experimental gateway

The mod now includes an **experimental JDA gateway manager**. Once the new build is verified, set `enabled = true` in the NeoForge server configuration (`svcdvclink-server.toml` under the world's `serverconfig` folder), and place your test tokens in `config/svcdvclink-discord.json`. Restart Minecraft. The manager will attempt up to `maxIdentities` gateway connections.

This is **not yet a working voice bridge**: no SVC group observation, Discord channel provisioning, per-guild avatar changes or audio routing is implemented. Start with one or two test bots and do not install on production until the mod is verified.

The gateway manager reports the number of JDA instances it initialized; that number is **not** proof the Discord sessions authenticated or became ready. Check Discord-side readiness during later integration testing.
