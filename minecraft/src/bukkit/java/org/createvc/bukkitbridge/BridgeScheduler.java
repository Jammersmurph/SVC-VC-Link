package org.createvc.bukkitbridge;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.function.Consumer;

/** Keep server state on one scheduler. Folia player work follows the entity across regions. */
class BridgeScheduler {
    final Plugin plugin;

    static BridgeScheduler create(Plugin plugin) {
        try {
            Class.forName("io.papermc.paper.threadedregions.RegionizedServer");
            return new Folia(plugin);
        } catch (ClassNotFoundException bukkit) {
            return new BridgeScheduler(plugin);
        } catch (ReflectiveOperationException unsupported) {
            throw new IllegalStateException("Incompatible Folia scheduler", unsupported);
        }
    }

    BridgeScheduler(Plugin plugin) { this.plugin = plugin; }
    void tick(Runnable task) { Bukkit.getScheduler().runTaskTimer(plugin, task, 1, 1); }
    void execute(Runnable task) { Bukkit.getScheduler().runTask(plugin, task); }
    void player(Player player, Runnable task) { task.run(); }
    void command(Runnable task) { task.run(); }

    // The shared plugin compiles against Spigot, which has no region scheduler types.
    private static final class Folia extends BridgeScheduler {
        private final Object global;
        private final Method execute, repeat, getScheduler, run;

        Folia(Plugin plugin) throws ReflectiveOperationException {
            super(plugin);
            var getter = Bukkit.class.getMethod("getGlobalRegionScheduler");
            global = getter.invoke(null);
            execute = getter.getReturnType().getMethod("execute", Plugin.class, Runnable.class);
            repeat = getter.getReturnType().getMethod("runAtFixedRate", Plugin.class, Consumer.class, long.class, long.class);
            getScheduler = Player.class.getMethod("getScheduler");
            run = getScheduler.getReturnType().getMethod("run", Plugin.class, Consumer.class, Runnable.class);
        }

        private static Object invoke(Method method, Object owner, Object... args) {
            try { return method.invoke(owner, args); }
            catch (ReflectiveOperationException failure) {
                throw new IllegalStateException("Cannot schedule Folia task", failure);
            }
        }

        @Override void tick(Runnable task) {
            invoke(repeat, global, plugin, (Consumer<?>) ignored -> task.run(), 1L, 1L);
        }
        @Override void execute(Runnable task) { invoke(execute, global, plugin, task); }
        @Override void command(Runnable task) { execute(task); }
        @Override void player(Player player, Runnable task) {
            if (plugin.isEnabled())
                invoke(run, invoke(getScheduler, player), plugin, (Consumer<?>) ignored -> task.run(), null);
        }
    }
}
