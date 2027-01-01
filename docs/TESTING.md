# Testing SVC-VC Link

Clone `https://github.com/Jammersmurph/SVC-VC-Link.git`. Use Linux x86-64, Java 21, Gradle 8.10.2, Python 3.11+, GCC and Go 1.26.8 or newer. The Forge build also uses a Java 17 toolchain, downloaded by Gradle if needed.

```sh
cd minecraft
python3 distribute.py
```

This runs Java tests, builds the mod and checks [packaged dependencies](PACKAGING.md). The optional `discord/` TypeScript harness has separate checks: run `npm install`, `npm run check`, `npm test` and `npm run build` there with Node.js 22+. It is not part of a server installation.

## Dedicated-server test

1. Install one matching JAR from `minecraft/build/distributions/<loader>/` on each [test server](COMPATIBILITY.md). Use `plugins/` for Paper, Purpur, Spigot and Folia, `mods/` for NeoForge, Forge and Fabric. Use matching Simple Voice Chat builds and add Fabric API on Fabric. Check [migration](CONFIG.md) before changing any credentials. On each server confirm SVC registers `svcvclink` once, both SVC adapter checks succeed and `/svcvc discord status` and `/svcvc fluxer status` respond.
2. Test [Discord](SETUP.md) and [Fluxer](FLUXER.md) separately, then together. Test Fluxer once with discovery and once with explicit API and gateway URLs. Check each [platform command](CONFIG.md#platform-commands-022), including that reloading one platform leaves the other connected. Confirm only `discord` and `fluxer` appear at the root for operators.
3. Join with a normal SVC client. Create a group and confirm the matching channel appears under the intended category. Verify a bot joins with your nickname. Join the channel with a separate human account.
4. Speak in both directions. Check individual volume sliders, speaking rings, silence, and the absence of bot echoes. Whispers and speech in other groups must not reach this call.
5. Repeat with a protected group. Check that a non-admin without a configured role cannot view or join, even with category access. Verify the assigned staff role can join.
6. Leave Minecraft first. Check retention while a human stays in voice, then leave voice and verify channel cleanup and bot reuse. Repeat after a gateway reconnect.

As a non-OP, verify `/svcvc` is hidden and the root and both administrative participant lists are denied. On Bukkit, repeat with only `svcvclink.admin` granted. Check `/vc` help and suggestions. As OP, verify both platform menus. Verify callers and speaking indicators stay on their own platform, and changing one display setting leaves the other platform unchanged. Grant level 3 or Bukkit OP and verify both provider config screens open. For Discord and Fluxer, check that `bot add` shows the history warning and `bot add dummy` reaches validation for the operator and local console. Verify ordinary players, RCON and command blocks cannot add bots. Check that `/svcdvc` is absent and Fluxer instance changes remain console-only. Use dummy data in an isolated test server.

Create `/vc group create "Test crew" "test pass" isolated true`. Verify an incorrect password fails, the correct one succeeds and group info lists both players. Confirm removal fails while occupied. Leave with both players and check the group remains listed until its creator removes it. Repeat for temporary, open and normal groups and verify native SVC clients see changes.

On each platform, start a session from a player without SVC, join the restricted room and verify two-way proximity with a nearby SVC client. Check range, concurrent speakers, whisper, group isolation, restart, stop, logout, capacity and nickname restoration. Check a different account cannot use the microphone or hear the mix.

Report the build commit, platform, provider, and observed results. Remove tokens, voice grants and private server details from logs. A gateway READY event alone does not verify voice.

For Fluxer → Minecraft, run `/svcvc fluxer status` before and after a separate human speaks in the matched channel. Compare the counts within one bridge session. `received` counts transport packets reaching Java, `filtered` counts packets rejected by the channel and human roster checks, and `no target` means no usable SVC channel or connected group member. `decoded` includes silence, `invalid Opus` counts rejected packets, and `speech sent` counts non-silent 20 ms frames submitted to SVC. Confirm playback with a listening player. Check `errors` for receive exceptions.
