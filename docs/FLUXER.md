# Fluxer development preview

Use a Linux x86-64 Minecraft server, Java 21 and Simple Voice Chat. The development JAR bundles the LiveKit client. No player-side changes or separate bridge service are needed. Fluxer must offer LiveKit voice over WSS. Peer-to-peer rooms are unsupported. Live Fluxer interoperability is still being tested.

1. Create one bot application on your Fluxer instance for each simultaneous Minecraft speaker (1–30). Invite each bot to the same guild. Grant View Channel, Connect, Speak and Change Nickname. The first bot also needs Manage Channels and permission to edit permission overwrites (Manage Roles).
2. Start the server once. Edit only the `fluxer` object inside `config/svcvclink.json` privately on the server. Use raw bot tokens without a `Bot ` prefix. Never reuse Discord credentials.

```json
{
  "enabled": true,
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

Preserve generated `owner` and `channelMappings` fields on edits. Let managed channels empty and be removed before changing destinations. Keep this file out of source control and screenshots.

Building the Linux artifact requires GCC, Go 1.26.8 or later, Java 21 and Gradle 8.10.2. Run `gradle build` from `minecraft/`.
