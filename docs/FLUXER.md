# Fluxer setup

Use a Linux x86-64 Minecraft server, Java 21 or newer and Simple Voice Chat. Each JAR bundles the LiveKit client. No player-side changes or separate bridge service are needed. Fluxer may advertise its LiveKit endpoint as HTTPS or WSS. The mod connects over WSS and preserves reverse-proxy paths such as `/livekit`. Peer-to-peer rooms are unsupported.

## Create → add → invite

Create one bot application on your Fluxer instance for each simultaneous Minecraft speaker. Leave the OAuth2 code grant requirement off. Grant View Channel, Connect, Speak and Change Nickname. The first bot also needs Manage Channels and permission to edit permission overwrites (Manage Roles).

On a fresh install, set the destination **before adding tokens**. Use the server console without a leading slash. Skip the instance command for hosted Fluxer (`https://fluxer.com`) or if you already configured explicit endpoints. Setting the instance clears previous endpoint overrides, guild, category and staff roles; it requires a disabled provider with no tokens or owned channels.

```text
svcvc fluxer config instance https://chat.example.org
svcvc fluxer config guild <guildId>
svcvc fluxer config category <categoryId>
svcvc fluxer bot add <token>
```

Instance changes are console-only. Operators can also run `/svcvc fluxer bot add <token>` in game. Command history and logs may retain tokens. To avoid this, use the file setup below. The mod validates each bot against the configured instance, saves it and prints an invite. Approve the invite in the correct guild. Repeat `bot add` and approval for each additional bot.

Operators can retrieve the invite and activate the bridge in Minecraft:

```text
/svcvc fluxer bot invite 1
/svcvc fluxer config enabled true
/svcvc fluxer bot list
/svcvc fluxer status
```

Leave `maxIdentities` at 30 unless you run a large server with a large community. `/svcvc fluxer config maxBots <count>` sets a positive active limit independently of Discord. If already enabled, run `/svcvc fluxer reload` after inviting. Removing a slot with `/svcvc fluxer bot remove 1` renumbers later slots and leaves the bot in the guild. Removing the last token disables Fluxer. These commands do not restart Discord.

## Private file setup

1. Create and invite bots as above, or retrieve invites after entering the tokens with `/svcvc fluxer bot invite <slot>`.
2. Start the server once. Edit only the `fluxer` object inside `config/svcvclink.json` privately on the server. Use raw bot tokens without a `Bot ` prefix. Never reuse Discord credentials.

```json
{
  "enabled": true,
  "maxIdentities": 30,
  "instance": "https://fluxer.com",
  "apiUrl": "",
  "gatewayUrl": "",
  "guildId": "123456789012345678",
  "categoryId": "234567890123456789",
  "botTokens": ["REPLACE_WITH_FLUXER_BOT_TOKEN"],
  "privateGroupRoleIds": []
}
```

3. For self-hosting, replace `instance` with the trusted HTTPS origin. Discovery reads `/.well-known/fluxer`. If discovery is unavailable, set **both** `apiUrl` (e.g. `https://chat.example.org/api`) and `gatewayUrl` (e.g. `wss://chat.example.org/gateway`). The mod adds `/v1` and gateway query parameters. Only configure endpoints you trust with bot credentials. The gateway supplies the LiveKit endpoint and room grant.
4. Run `/svcvc fluxer reload`, then `/svcvc fluxer status` as an operator. Fluxer is enabled independently of Discord. Create an SVC group and check the matching voice channel and `[Fluxer]` participants. If both providers are enabled, Minecraft microphone audio goes to both.

Protected groups deny everyone view/connect and grant access to bridge bots and the Fluxer roles in `privateGroupRoleIds`. Guild administrators can bypass restrictions. Passwords stay in SVC. Test permissions with a non-admin account before use.

From 0.2.2, use `/svcvc fluxer config show` to review settings and `/svcvc fluxer config privateRoles list`, `add <roleId>`, `remove <roleId>` or `clear` to manage staff access. Role edits restart enabled Fluxer gateways. `/svcvc fluxer sync` requests a channel permission refresh on the next sync pass.

Preserve generated `owner` and `channelMappings` fields on edits. Let managed channels empty and be removed before changing destinations. Keep this file out of source control and screenshots.

Building the Linux artifacts requires GCC, Go 1.26.8 or later, Java 21 and Gradle 8.10.2. Follow the [build steps](TESTING.md).
