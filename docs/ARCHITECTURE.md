# Architecture decision: Minecraft-first (ADR-001)

Status: **Accepted as project direction; implementation pending**.

SVC-DVC-Link is primarily a **NeoForge 1.21.1 Java 21 mod**. The dedicated Minecraft server owns the voice bridge and Discord bot connections. A separate TypeScript service is **not required** for production.

## Responsibilities

**Server-side NeoForge mod**
- Observe Simple Voice Chat group membership through its verified public API.
- Own Discord bot identities and connections (up to 30 slots).
- Synchronize SVC groups with Discord channels, respecting privacy and permissions.
- Bridge audio in both directions, preserving individual speakers, with loop prevention and bounded buffering.
- Store configuration and secrets in server-side configuration only; never synchronize bot tokens to clients.
- Reconnect, clean up channels, and gracefully shut down.

**Optional client-side integration**
- Render Discord participants in the SVC group UI without pretending they are Minecraft player entities.
- Receive only safe, sanitized display and speaking state from the server.

**Optional tooling**
- The existing `discord/` TypeScript code is retained as a protocol and experimental test harness. It is **not** the planned production runtime.
- Cloudflare is not required.

## Technical gates

1. Verify the exact Simple Voice Chat API artifact/version and NeoForge integration events.
2. Choose and test a Java Discord gateway/voice implementation compatible with multiple bot identities. Verify receive support, Opus handling, licensing and rate limits.
3. Prove one Minecraft speaker -> one Discord bot and one Discord speaker -> Minecraft.
4. Implement guild-specific nickname/avatar updates with throttling.
5. Expand to two bots, then up to 30 with load tests.

## Safety and operations

Never log bot tokens, expose them through Minecraft commands, or include them in the mod jar. Avoid blocking the Minecraft server thread with networking or audio work. Keep queues bounded. Discord applications must be provisioned manually and operated within Discord policies.
