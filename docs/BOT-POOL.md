# SVC-VC Link bot pools

Each provider leases one bot per simultaneous Minecraft participant in a bridged group. A bot can be reused after the participant leaves. External listeners do not need slots.

For example, two people in one SVC group and three in another need five bots on Discord. If you also enable Fluxer, full coverage needs five separate Fluxer bots. With fewer slots, extra Minecraft participants wait for capacity rather than sharing a microphone.

- **Discord:** add distinct tokens to `discord.botTokens` and set `/svcvc config maxBots <1–30>`. Every active bot needs Server Members Intent. See the [setup guide](SETUP.md).
- **Fluxer:** use `svcvc fluxer bot add <token>` in the console or edit `fluxer.botTokens`. The first bot manages channels. Set `/svcvc fluxer config maxBots <1–30>` for active capacity. See [Fluxer setup](FLUXER.md).

Grant Change Nickname so leased bots can display player names. Use `/svcvc reload` after editing the [private configuration](CONFIG.md).
