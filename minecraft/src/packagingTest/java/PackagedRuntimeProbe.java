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
        Path temporary = Files.createTempDirectory("svcdvc-packaged-runtime-");
        try {
            List<URL> libraries = new ArrayList<>();
            try (ZipFile mod = new ZipFile(args[0])) {
                for (var entry : mod.stream().filter(e -> e.getName().startsWith("META-INF/jarjar/")
                        && e.getName().endsWith(".jar")).toList()) {
                    Path extracted = temporary.resolve(Path.of(entry.getName()).getFileName());
                    try (var input = mod.getInputStream(entry)) {
                        Files.copy(input, extracted);
                    }
                    libraries.add(extracted.toUri().toURL());
                }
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
                loader.loadClass("com.google.crypto.tink.subtle.XChaCha20Poly1305")
                        .getConstructor(byte[].class).newInstance((Object) new byte[32]);
                loader.loadClass("net.dv8tion.jda.api.JDABuilder")
                        .getMethod("createLight", String.class, java.util.Collection.class)
                        .invoke(null, "packaging-test-not-a-real-token", List.of());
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
