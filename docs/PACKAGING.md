# SVC-VC Link runtime packaging

## Universal server JAR

Follow the [build and verification steps](TESTING.md). Publish only the JAR under
`minecraft/fabric/build/universal/`. The two `build/libs/` directories contain
intermediate builds.

The NeoForge base uses Mojang names. Loom compiles the shared sources under
`org.createvc.fabricbridge` and remaps that copy to Fabric intermediary names.
Each loader selects its own entry point, SVC registration and mixin configuration.
Both use the same native transport and nested libraries in `META-INF/jarjar/`.
`verifyUniversal` checks both dependency lists and entry points. The final
runtime probe tests the packaged audio libraries, not a live call.

## Fluxer

On Linux x86-64, Gradle builds `minecraft/fluxvoice` with Go 1.26.8+ and GCC as a shared library. `processResources` embeds `linux-x86-64/libfluxvoice.so` in the mod. Minecraft supplies JNA. The mod loads the library when Fluxer is enabled; no Go installation or separate process is required at runtime. Other build hosts omit the library.

## Discord

`privateTink` packages Tink with its own relocated Protobuf classes. This avoids a Java module conflict with GriefLogger, which also exports `com.google.protobuf`.

libdave-jvm 0.2.0's `api` owns `DaveFactory`, while `impl-jni` owns
`NativeDaveFactory`. Both contain classes in `moe.kyokobot.libdave`, `.impl`
and `.netty`. Separate NeoForge Jar-in-Jar entries cause JPMS split-package
failures; excluding the API instead removes required classes.

`mergedDave` combines the API, JNI implementation, JDA adapter and three
platform-native artifacts into one library module. Nothing is relocated:
JNI class names and `/natives/` paths remain unchanged. Its input configuration
is non-transitive so unrelated libraries cannot accidentally be merged.
`lava-common` (the native loader) is packaged separately.

ModDevGradle Jar-in-Jar does not automatically embed transitive libraries.
JDA's runtime dependencies are explicitly packaged, except libraries supplied
by Minecraft (including SLF4J, Gson, JNA and commons-io). When updating JDA,
inspect its POM and resolved runtime graph and review this list.

`mergedOpus` combines `opus-java-api` and `opus-java-natives` into one module.
Its native loader uses class-relative resource lookup; putting native resources
in a separate JPMS module makes them invisible even when a flat-classpath test
can find them. The build checks same-module ownership and JPMS resource access,
and runs a real Opus decoder against a 20 ms silence frame.

## Build checks

Run `gradle clean build --no-daemon` with Java 21 and Gradle 8.10.2.
In addition to unit tests, this runs:

- `verifyBundledDave`: examines the final distributable and its nested JARs,
  checks required runtime classes/native resources, and rejects duplicate
  classes and split packages across bundled modules.
- `verifyPackagedRuntime`: extracts the nested libraries from the final JAR
  into an isolated loader with only selected Minecraft-supplied libraries.
  Loads DAVE, checks its supported protocol, allocates/frees native encryption
  handles, constructs the JDA adapter/builder, decodes an Opus frame and constructs Tink's
  voice cipher. No Discord credentials or network login are used.

These checks do not replace a real dedicated-server startup or an audio test.
Only Linux x86-64 natives were exercised; Windows/macOS resources are included
but have not been runtime-tested.

## Server verification (2026-11-02)

The packaged candidate was tested on the original Discord test
instance on `legion-pc`, using Minecraft 1.21.1, NeoForge 21.1.250 and Simple
Voice Chat 2.6.27, with the bridge enabled. Both Java 21 and Java 25 runs:

- Reached Minecraft's `Done` state without missing classes/module conflicts.
- Successfully loaded `dave-jvm` from the packaged native resource.
- Authenticated one configured Discord bot and reached READY.
- Responded to the status command and shut down cleanly.

The initial configuration had an invalid token and missing guild access. After
the operator corrected credentials and approved the bot invites, two bots reached
READY. Subsequent real-server tests confirmed audio in both directions, channel
creation/naming, player nicknames after granting Change Nickname, and keeping an
SVC group available while a human remained in Discord.

Startup now explicitly verifies the Opus decoder and SVC persistence accessor.
SVC 2.6.27 only allows cancellation of removal for persistent groups. A narrow
server-side accessor temporarily marks bridge-retained groups persistent, without
reading or copying their passwords; the bridge removes its retained groups when
both sides are empty. Existing plugin-created persistent groups are not adopted.
