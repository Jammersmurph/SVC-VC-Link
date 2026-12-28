# Testing SVC-VC Link

Clone `https://github.com/Jammersmurph/SVC-VC-Link.git`. Use Java 21 and Gradle 8.10.2. For the full Linux x86-64 build, install GCC and Go 1.26.8 or newer.

```sh
cd minecraft
gradle clean build --no-daemon
gradle -p fabric clean build --no-daemon
gradle verifyPackagedRuntime -Puniversal --no-daemon
```

This runs Java tests, builds the mod and checks [packaged dependencies](PACKAGING.md). The optional `discord/` TypeScript harness has separate checks: run `npm install`, `npm run check`, `npm test` and `npm run build` there with Node.js 22+. It is not part of a server installation.

## Dedicated-server test

1. Install the same JAR from `minecraft/fabric/build/universal/` on separate [test servers](COMPATIBILITY.md). Use `plugins/` for Paper, Purpur and Spigot, `mods/` for NeoForge and Fabric. Use matching Simple Voice Chat builds and add Fabric API on Fabric. Check [migration](CONFIG.md) before changing any credentials. On each server confirm SVC registers `svcvclink` once, both SVC adapter checks succeed and `/svcvc discord status` and `/svcvc fluxer status` respond.
2. Test [Discord](SETUP.md) and [Fluxer](FLUXER.md) separately, then together. Test Fluxer once with discovery and once with explicit API and gateway URLs. Check each [platform command](CONFIG.md#platform-commands-022), including that reloading one platform leaves the other connected. Confirm `/svcvc status` still reports Discord and `/svcvc reload` reloads both.
3. Join with a normal SVC client. Create a group and confirm the matching channel appears under the intended category. Verify a bot joins with your nickname. Join the channel with a separate human account.
4. Speak in both directions. Check individual volume sliders, speaking rings, silence, and the absence of bot echoes. Whispers and speech in other groups must not reach this call.
5. Repeat with a protected group. Check that a non-admin without a configured role cannot view or join, even with category access. Verify the assigned staff role can join.
6. Leave Minecraft first. Check retention while a human stays in voice, then leave voice and verify channel cleanup and bot reuse. Repeat after a gateway reconnect.

On Bukkit, check `/svcvc` tab completion as an ordinary player: only `participants` should appear. Grant `svcvclink.admin` and verify that both provider config screens open. Check that the `bot add` token argument still requires the local console and that `/svcdvc` applies the same permissions. Use dummy data in an isolated test server.

Report the build commit, platform, provider, and observed results. Remove tokens, voice grants and private server details from logs. A gateway READY event alone does not verify voice.

For Fluxer → Minecraft, run `/svcvc fluxer status` before and after a separate human speaks in the matched channel. Compare the counts within one bridge session. `received` counts transport packets reaching Java, `filtered` counts packets rejected by the channel and human roster checks, and `no target` means no usable SVC channel or connected group member. `decoded` includes silence, `invalid Opus` counts rejected packets, and `speech sent` counts non-silent 20 ms frames submitted to SVC. Confirm playback with a listening player. Check `errors` for receive exceptions.
