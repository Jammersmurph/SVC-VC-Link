# Discord runtime packaging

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

## Build checks

Run `gradle clean build --no-daemon` with Java 21 and Gradle 8.10.2.
In addition to unit tests, this runs:

- `verifyBundledDave`: examines the final distributable and its nested JARs,
  checks required runtime classes/native resources, and rejects duplicate
  classes and split packages across bundled modules.
- `verifyPackagedRuntime`: extracts the nested libraries from the final JAR
  into an isolated loader with only selected Minecraft-supplied libraries.
  Loads DAVE, checks its supported protocol, allocates/frees native encryption
  handles, constructs the JDA adapter/builder, loads Opus and constructs Tink's
  voice cipher. No Discord credentials or network login are used.

These checks do not replace a real dedicated-server startup or an audio test.
Only Linux x86-64 natives were exercised; Windows/macOS resources are included
but have not been runtime-tested.

## Server verification (2026-11-02)

The packaged candidate was tested on the existing `SVCDVCLinkTesting01`
instance on `legion-pc`, using Minecraft 1.21.1, NeoForge 21.1.250 and Simple
Voice Chat 2.6.27, with the bridge enabled. Both Java 21 and Java 25 runs:

- Reached Minecraft's `Done` state without missing classes/module conflicts.
- Successfully loaded `dave-jvm` from the packaged native resource.
- Authenticated one configured Discord bot and reached READY.
- Responded to `svcdvc status` and shut down cleanly.

Token slot 1 was rejected with `InvalidTokenException`; the other bot could
not see the configured guild. No voice connection or end-to-end audio was
verified. Correct the local credentials/guild access before audio testing.
Credentials and Discord configuration were not changed during verification.
