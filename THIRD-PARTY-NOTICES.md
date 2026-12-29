# Third-party software in SVC-VC Link

The project license applies to SVC-VC Link's original software, not to
third-party components. In the mod JAR, see `META-INF/licenses/` and the
notices inside individual libraries under `META-INF/jarjar/`.
The Fabric builds add Fabric loader metadata
(`fabric.mod.json`) to nested libraries without changing their classes.

The Fabric JAR's 1.16.5 / 1.18.2 runtime also bundles JNA 5.14.0 (Apache 2.0) and SLF4J API
2.0.17 (MIT). See `META-INF/LICENSE` and `META-INF/LICENSE.txt` in
their respective nested JARs.

## Java and native libraries

The following dependencies use the [Apache License 2.0](licenses/apache-2.0.txt):

- JDA, nv-websocket-client, OkHttp, Okio, Kotlin standard library
- Apache Commons Collections, Jackson annotations, core and databind
- lava-common, opus-java and libdave-jvm
- Google Tink

The bridge repackages the opus-java modules together and the libdave-jvm
modules together. To avoid Java module conflicts, private bundles relocate
Protobuf and Tink's references to it, and Jackson and JDA's references to it.
Additional terms:

- [Discord libdave](licenses/libdave-license.txt)
- [Opus](licenses/opus-license.txt)
- [Protocol Buffers](licenses/protobuf-license.txt)

## Trove Core 3.1.0

This software uses **Trove Core**, distributed separately inside the JAR
under the [GNU Lesser General Public License 2.1](licenses/lgpl-2.1.txt).
See the source headers for copyright holders and applicable later-version
permissions. Trove is provided without warranty.

The unmodified Maven Central `net.sf.trove4j:core:3.1.0` binary is in
`META-INF/jarjar/core-3.1.0.jar` in the NeoForge base build. The Fabric
build adds loader metadata at the same archive path; retain its
`fabric.mod.json` when replacing the library. Its upstream source archive
is included at `META-INF/licenses/trove/core-3.1.0-sources.zip` and available
[from Maven Central](https://repo.maven.apache.org/maven2/net/sf/trove4j/core/3.1.0/core-3.1.0-sources.jar).

You may modify the application for your own use and reverse engineer it
for debugging such modifications as permitted by the LGPL. To use a
modified, interface-compatible Trove library, replace the nested Trove JAR
at the same path in a copy of the mod archive, keeping its name and the
other archive entries intact. No SVC-VC Link source rebuild is needed.

## Fluxer voice transport

Linux x86-64 builds include a Go shared library using the LiveKit Go SDK,
Pion WebRTC and their dependencies. The build collects the Go toolchain
license and linked module license and notice files in
`META-INF/licenses/fluxvoice.txt`. Module versions are pinned in
`minecraft/fluxvoice/go.mod` and `go.sum`.

Minecraft, NeoForge and Simple Voice Chat are installed separately and are
not licensed under SVC-VC Link's terms.
