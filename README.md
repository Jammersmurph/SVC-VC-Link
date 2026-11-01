# SVC-DVC-Link

Private development monorepo for bridging **Simple Voice Chat** (Minecraft 1.21.1 / NeoForge) with Discord voice.

**Status: foundation only.** No live audio, Discord voice bots, ephemeral channels or SVC UI extensions are implemented yet.

## Goals
- Sync Simple Voice Chat groups to ephemeral Discord voice channels.
- Bidirectional audio with individual Minecraft player representations in Discord (up to **30** concurrent Minecraft players).
- Show individual Discord participants inside Minecraft through an optional client-side integration.
- Handle private groups, reconnection, speaker identity and audio loop prevention.

## Projects
- `minecraft/` — Java 21 NeoForge mod skeleton.
- `discord/` — TypeScript Node.js control service.
- `protocol/` — Versioned control-message specification.
- `.github/workflows/` — CI.

## Development
Node.js 22+, Java 21 and Gradle 8.10.2 are required.

```bash
cd discord
npm install
npm run check
npm test
npm run build
BRIDGE_TOKEN="$(openssl rand -hex 32)" npm start
```

The service listens on `127.0.0.1:8765` by default. The Java module can be built with `cd minecraft && gradle build`; CI installs Gradle explicitly. A Gradle wrapper and reproducible Node lockfile should be added once dependency resolution is verified.

## Security
Keep `BRIDGE_TOKEN` and Discord bot tokens out of git. Use TLS or a trusted private tunnel when deploying the bridge on another machine. Group privacy must be preserved across both platforms. The initial WebSocket service only validates and acknowledges control messages; it does not yet reconcile state.

## Next milestones
1. Verify exact Simple Voice Chat API/version, group events and client UI extension points.
2. Implement authenticated Java-to-Node control connection and authoritative group snapshots.
3. Prototype **one** Discord voice bot and **one** Minecraft player with bidirectional audio.
4. Implement pool of up to 30 authorized Discord bot identities, participant UI and load tests.

Discord webhooks cannot create voice participants. Separate bot identities require separately provisioned Discord applications, and Discord voice receive functionality needs validation before committing to the full architecture.
