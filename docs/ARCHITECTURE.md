# SVC-VC Link architecture

`NeoForgeBridge` and `FabricBridge` connect their loader's dedicated-server lifecycle, command and tick events to `SvcVcLink`. Only the matching entry point runs. `VoicechatIntegration` observes Simple Voice Chat group changes and microphone packets. Clients need only SVC. The TypeScript [protocol harness](../protocol/README.md) is independent.

## Group lifecycle

Each enabled provider has its own [identity pool](BOT-POOL.md). A group receives a managed voice channel and each assigned player gets a bot microphone. The bridge records channel ownership in [server-only JSON](CONFIG.md). A temporary group can be retained while an external human remains in voice.

`GroupChannelAccess` plans public category overrides or restricted access for password-protected groups. Protected channels deny everyone view and connect, then permit configured roles and required bot identities. Only the password-presence flag crosses the SVC boundary.

## Audio and presence

- **Discord:** `DiscordGroupSynchronizer` handles channel reconciliation. `DiscordBotManager` manages JDA gateways, DAVE voice connections and nicknames. Human receive streams are encoded separately for Minecraft.
- **Fluxer:** `FluxerBridge` coordinates REST requests, assignments and SVC targets. `FluxerGateway` handles WebSocket identification, heartbeats, voice updates and grants. The embedded Go library connects to LiveKit via JNA, publishes Opus and returns remote microphone packets tagged with the participant ID.
- **Minecraft:** external identities are scoped by provider and group. `VirtualDiscordRoster` combines both providers for the stock SVC group list. Each participant's audio channel and roster entry share a UUID, which lets SVC apply individual volume settings and display speaking indicators.

Network setup runs outside the server tick. Each provider receives Minecraft speech directly; there is no Discord-to-Fluxer relay.
