import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.zip.ZipFile;

/** No Gradle/JDA compile classpath: exercise only the distributable plus server libraries. */
public final class PackagedRuntimeProbe {
    public static void main(String[] args) throws Exception {
        Path temporary = Files.createTempDirectory("svcvc-packaged-runtime-");
        try {
            List<URL> libraries = new ArrayList<>();
            libraries.add(Path.of(args[0]).toUri().toURL());
            Path opusModule = null;
            try (ZipFile mod = new ZipFile(args[0])) {
                for (var entry : mod.stream().filter(e -> e.getName().startsWith("META-INF/jarjar/")
                        && e.getName().endsWith(".jar")).toList()) {
                    Path extracted = temporary.resolve(Path.of(entry.getName()).getFileName());
                    try (var input = mod.getInputStream(entry)) {
                        Files.copy(input, extracted);
                    }
                    libraries.add(extracted.toUri().toURL());
                    if (entry.getName().endsWith("svcvc-opus-java-1.1.1.jar")) opusModule = extracted;
                }
            }
            if (opusModule == null) throw new AssertionError("Missing merged Opus module");
            var finder = java.lang.module.ModuleFinder.of(opusModule);
            String moduleName = finder.findAll().iterator().next().descriptor().name();
            var configuration = ModuleLayer.boot().configuration().resolve(finder,
                    java.lang.module.ModuleFinder.of(), java.util.Set.of(moduleName));
            var layer = ModuleLayer.boot().defineModulesWithOneLoader(configuration, ClassLoader.getPlatformClassLoader());
            Class<?> nativeUtil = layer.findLoader(moduleName).loadClass("club.minnced.opus.util.NativeUtil");
            try (var resource = nativeUtil.getResourceAsStream("/natives/linux-x86-64/libopus.so")) {
                if (resource == null) throw new AssertionError("Opus resource invisible from its JPMS module");
            }
            for (int i = 1; i < args.length; i++) libraries.add(Path.of(args[i]).toUri().toURL());
            try (var loader = new URLClassLoader(libraries.toArray(URL[]::new), ClassLoader.getPlatformClassLoader())) {
                Thread.currentThread().setContextClassLoader(loader);
                Class<?> factoryType = loader.loadClass("moe.kyokobot.libdave.NativeDaveFactory");
                factoryType.getMethod("ensureAvailable").invoke(null);
                Object factory = factoryType.getConstructor().newInstance();
                int protocol = (Integer) factoryType.getMethod("maxSupportedProtocolVersion").invoke(factory);
                if (protocol < 1) throw new AssertionError("No supported DAVE protocol");
                for (String kind : List.of("Encryptor", "Decryptor")) {
                    try (var handle = (AutoCloseable) factoryType.getMethod("create" + kind).invoke(factory)) {
                        if (handle == null) throw new AssertionError("Missing native " + kind);
                    }
                }
                loader.loadClass("moe.kyokobot.libdave.jda.LDJDADaveSessionFactory")
                        .getConstructor(loader.loadClass("moe.kyokobot.libdave.DaveFactory")).newInstance(factory);
                loader.loadClass("club.minnced.opus.util.OpusLibrary").getMethod("loadFromJar").invoke(null);
                loader.loadClass("org.createvc.voicebridge.OpusRuntime").getMethod("ensureDecoderAvailable").invoke(null);
                loader.loadClass("com.google.crypto.tink.subtle.XChaCha20Poly1305")
                        .getConstructor(byte[].class).newInstance((Object) new byte[32]);
                loader.loadClass("net.dv8tion.jda.api.JDABuilder")
                        .getMethod("createLight", String.class, java.util.Collection.class)
                        .invoke(null, "packaging-test-not-a-real-token", List.of());
                var data = loader.loadClass("net.dv8tion.jda.api.utils.data.DataObject");
                var parsed = data.getMethod("fromJson", String.class).invoke(null, "{\"voice\":\"ready\"}");
                if (!"ready".equals(data.getMethod("getString", String.class).invoke(parsed, "voice")))
                    throw new AssertionError("JDA's private Jackson failed to parse JSON");
                System.out.println("Packaged runtime verified: DAVE protocol " + protocol
                        + ", native handles, JDA adapter/builder, Opus and Tink");
            }
        } finally {
            try (var paths = Files.walk(temporary)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
    }
}
