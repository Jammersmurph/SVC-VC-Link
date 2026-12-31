# SVC-VC Link bot pools

Each provider leases one bot per simultaneous Minecraft participant in a bridged group. A bot can be reused after the participant leaves. External listeners do not need slots.

For example, two people in one SVC group and three in another need five bots on Discord. If you also enable Fluxer, full coverage needs five separate Fluxer bots. With fewer slots, extra Minecraft participants wait for capacity rather than sharing a microphone.

Leave `maxIdentities` at **20 per provider** unless you run a large server with a large community. Only the first `maxIdentities` tokens can connect. Starting in 0.2.2 you can raise either limit above 20 or lower it without removing saved tokens.

- **Discord:** add distinct tokens to `discord.botTokens`. `/svcvc discord config maxBots <count>` sets the active limit. Every active bot needs Server Members Intent. See the [setup guide](SETUP.md).
- **Fluxer:** add distinct tokens to `fluxer.botTokens`. The first bot manages channels. `/svcvc fluxer config maxBots <count>` sets the active limit. See [Fluxer setup](FLUXER.md).

Operators can also use the [bot add commands](CONFIG.md). Command history and server logs can retain tokens.

Grant Change Nickname so leased bots can display player names. Use `/svcvc discord reload` or `/svcvc fluxer reload` for the platform you changed after editing the [private configuration](CONFIG.md).
