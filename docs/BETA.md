# SVC-VC Link 0.1.0 Beta 1

> Historical Discord-only build. These commands refer to the original release. For new builds use the [upgrade guide](CONFIG.md).

Experimental server-side release for Minecraft 1.21.1 / NeoForge.

## Verified on the test server

- Minecraft → Discord and human Discord → Minecraft audio.
- Automatic Discord voice-channel creation with the SVC group's name.
- One bot identity per assigned Minecraft player, temporarily using that player's
  guild nickname (requires Change Nickname permission).
- Groups stay open in Minecraft and Discord while a human remains in Discord.
- Human Discord participants appear as `[Discord] Name` in SVC's normal group
  list, using the standard SVC client and default Minecraft heads.

## Requirements and installation

Use Minecraft 1.21.1, NeoForge 21.1.x, Java 21 or compatible newer Java, and the
Simple Voice Chat server mod. The live test used NeoForge 21.1.250 and SVC
2.6.27; the project builds against NeoForge 21.1.256. SVC-specific retention and
roster adapters were tested with SVC 2.6.27, not arbitrary SVC versions.

1. Stop the Minecraft server and remove older SVC-VC Link JARs from `mods/`.
2. Install the beta JAR alongside Simple Voice Chat. Keep your configuration.
3. Start the server. Configure the Discord guild/category and bot identities
   using [the configuration guide](https://github.com/Jammersmurph/SVC-VC-Link/blob/67b1639/docs/DISCORD-CONFIG.md).
4. Enable Server Members Intent for each bot, approve its invite, and grant the
   required channel/voice permissions plus Change Nickname.
5. Enable the bridge, then create/join an SVC group to test.

No separate Node/TypeScript service, second machine, or extra client mod is
required. Players need only normal Simple Voice Chat.

## Important limitations

- Discord audio is still mixed by group. Native per-person speaking rings and
  individual volume/mute sliders are **not wired to virtual Discord entries**.
  This is the next planned improvement, not a feature of this beta.
- Avatars remain default heads/static bot pictures.
- Retention is session-only; groups are not reconstructed after server restarts.
- This is a beta, not a production-stability guarantee. Windows/macOS native
  resources are included but have not been runtime-tested; Linux x86-64 was tested.
- Console token commands can be recorded by AMP/console history. Never enter
  tokens in player chat or share them in screenshots/support messages. Editing
  the private JSON file remains the safer way to enter credentials.

Chat/action-bar indicators are optional. To hide them while using the native list:

```text
/svcvc discord participants settings messages false
/svcvc discord participants settings actionBar false
```

The attached beta preserves the exact server-tested binary. Its internal mod
metadata remains `0.1.0`; the release tag identifies it as `v0.1.0-beta.1`.
