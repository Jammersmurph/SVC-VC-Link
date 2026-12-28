package org.createvc.bukkit;

import org.bukkit.plugin.java.JavaPlugin;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipFile;

/** Bukkit does not resolve Fabric/NeoForge nested libraries. Load the same bundled copies offline. */
public final class BukkitBridge extends JavaPlugin {
    private final List<Path> files = new ArrayList<>();
    private URLClassLoader loader;
    private AutoCloseable runtime;

    @Override public void onEnable() {
        if (Runtime.version().feature() < 21) {
            getLogger().severe("SVC-VC Link requires Java 21 or newer.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        try {
            var directory = Files.createTempDirectory("svcvc-bukkit-");
            files.add(directory);
            var urls = new ArrayList<URL>();
            try (var jar = new ZipFile(getFile())) {
                for (var entry : jar.stream().filter(e -> e.getName().equals("META-INF/svcvc/bukkit.jar")
                        || e.getName().matches("META-INF/jarjar/[^/]+\\.jar")).toList()) {
                    var file = directory.resolve(Path.of(entry.getName()).getFileName());
                    files.add(file);
                    try (var input = jar.getInputStream(entry)) { Files.copy(input, file); }
                    urls.add(file.toUri().toURL());
                }
            }
            loader = new RuntimeLoader(urls.toArray(URL[]::new), getClassLoader());
            var type = loader.loadClass("org.createvc.bukkitbridge.PluginRuntime");
            runtime = (AutoCloseable) type.getConstructor(JavaPlugin.class).newInstance(this);
            ((Runnable) runtime).run();
        } catch (IOException failure) {
            getLogger().severe("Could not unpack bridge libraries. Check the plugin JAR and free space and permissions in the Java temporary directory.");
            getServer().getPluginManager().disablePlugin(this);
        } catch (Exception | LinkageError failure) {
            Throwable cause = failure;
            while (cause.getCause() != null && cause.getCause() != cause) cause = cause.getCause();
            getLogger().severe("Bridge startup failed: " + cause.getClass().getSimpleName()
                    + ". Check the Simple Voice Chat plugin and Java version.");
            getServer().getPluginManager().disablePlugin(this);
        }
    }

    @Override public void onDisable() {
        try { if (runtime != null) runtime.close(); }
        catch (Exception | LinkageError e) { getLogger().warning("Bridge shutdown incomplete."); }
        try { if (loader != null) loader.close(); }
        catch (IOException e) { getLogger().warning("Could not close bridge libraries."); }
        for (int i = files.size() - 1; i >= 0; i--) {
            var file = files.get(i);
            try { Files.deleteIfExists(file); }
            catch (IOException e) { file.toFile().deleteOnExit(); }
        }
        files.clear();
        runtime = null;
        loader = null;
    }

    // Prefer our JDA, Kotlin, Jackson and JNI bindings over unrelated plugins' versions.
    private static final class RuntimeLoader extends URLClassLoader {
        RuntimeLoader(URL[] urls, ClassLoader parent) { super(urls, parent); }

        @Override protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            synchronized (getClassLoadingLock(name)) {
                var type = findLoadedClass(name);
                if (type == null && !name.startsWith("java.")) {
                    try { type = findClass(name); }
                    catch (ClassNotFoundException ignored) {}
                }
                if (type == null) return super.loadClass(name, resolve);
                if (resolve) resolveClass(type);
                return type;
            }
        }
    }
}
