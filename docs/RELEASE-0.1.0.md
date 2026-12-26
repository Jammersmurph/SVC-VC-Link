# SVC-VC Link 0.1.0

> Historical Discord-only build. These commands refer to the original release. For new builds use the [upgrade guide](CONFIG.md).

The first stable release, including the live-tested native-speaking update.

**Getting started:** [Step-by-step setup guide](https://github.com/Jammersmurph/SVC-VC-Link/blob/67b1639/docs/SETUP.md)
— bot creation, permissions, configuration, and expanding your bot pool.

## Features

- Two-way Minecraft ↔ Discord voice, excluding bot audio from inbound playback
  to prevent feedback.
- Automatic Discord voice channels matching SVC group names.
- Bot identities temporarily use their assigned Minecraft player's guild nickname.
- Groups remain available while human Discord participants remain in the call.
- Human Discord participants appear as `[Discord] Name` in the normal SVC group
  screen, with default heads and native speaking rings.
- Separate audio streams match each participant's native entry, enabling
  individual volume controls instead of Beta 1's group-wide mixed audio.
- Optional chat/action-bar presence, participant lists, and operator configuration.

## Compatibility and installation

Server-side only: no separate service or companion client mod. Players need
normal Simple Voice Chat.

Requires Minecraft **1.21.1**, NeoForge **21.1.x**, Java **21** or compatible newer
Java, and the Simple Voice Chat server mod. Live-tested with **NeoForge 21.1.250,
SVC 2.6.27, Linux x86-64**; built against NeoForge 21.1.256. The SVC-specific
roster and retention adapters target the tested version, not arbitrary SVC versions.

1. Stop the Minecraft server.
2. Replace older SVC-VC Link JARs in `mods/` with the release JAR. Preserve configuration.
3. Restart and follow the [setup guide](https://github.com/Jammersmurph/SVC-VC-Link/blob/67b1639/docs/SETUP.md) for new installations.
4. Ensure each bot has Server Members Intent enabled and the required channel,
   voice, and Change Nickname permissions.

Existing Beta 1 configurations remain usable. To hide the optional action bar:

```text
/svcdvc config presenceActionBar false
```

## Remaining limitations and security

- Default heads/static avatars only.
- Retention is session-only; non-persistent SVC groups are not reconstructed after restarts.
- Windows/macOS native resources are included but have not been runtime-tested.
- Console token commands may be recorded in AMP/console history. Prefer editing
  the private JSON configuration; never enter tokens in player chat or share them.
- Validate permissions and backups before deploying beyond the tested environment.

The release attachment is the exact JAR verified on the test server. Its SHA-256
is provided in the attached `SHA256SUMS`. Beta 1 remains available unchanged.
