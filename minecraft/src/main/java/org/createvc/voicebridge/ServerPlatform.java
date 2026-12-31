package org.createvc.voicebridge;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import java.net.URI;
import java.util.function.Predicate;

final class ServerPlatform {
    static final Class<?> RECIPIENT = ServerPlayer.class;
    static ServerPlayer recipient(ServerPlayer player) { return player; }

    static final Predicate<CommandSourceStack> ADMIN = permission(3);
    private static final Predicate<CommandSourceStack> OWNER = permission(4);
    // 26.4 only serializes vanilla permission checks. Always recheck the sender at execution.
    static final Predicate<CommandSourceStack> CONSOLE = OWNER.getClass().getName()
            .equals("net.minecraft.server.permissions.PermissionProviderCheck") ? OWNER : ServerPlatform::isConsole;

    // 1.21.11 replaced numeric levels with the vanilla admin and owner predicates.
    @SuppressWarnings("unchecked")
    private static Predicate<CommandSourceStack> permission(int level) {
        boolean intermediary = Commands.class.getName().endsWith(".class_2170");
        String field = intermediary ? (level == 3 ? "field_31840" : "field_31841")
                : (level == 3 ? "LEVEL_ADMINS" : "LEVEL_OWNERS");
        try {
            Class<?> levels;
            try { levels = Class.forName("net.minecraft.commands.CommandPermissionLevels"); }
            catch (ClassNotFoundException older) { levels = Commands.class; }
            var check = levels.getField(field);
            if (check.getType() != int.class) {
                var factory = Commands.class.getMethod(intermediary ? "method_71774" : "hasPermission", check.getType());
                return (Predicate<CommandSourceStack>) factory.invoke(null, check.get(null));
            }
        } catch (NoSuchFieldException legacy) {
            // Some earlier versions inline the level constants.
        } catch (ReflectiveOperationException incompatible) {
            throw new IllegalStateException("Cannot resolve Minecraft command permissions", incompatible);
        }
        return source -> source.hasPermission(level);
    }

    static boolean isConsole(CommandSourceStack source) {
        return source.source == source.getServer() && source.getEntity() == null && OWNER.test(source);
    }

    static boolean canAddBot(CommandSourceStack source) {
        return isConsole(source) || (source.getEntity() instanceof ServerPlayer && ADMIN.test(source));
    }

    static String playerName(ServerPlayer player) {
        return player.getName().getString();
    }

    static Component link(String label, ClickEvent.Action action, String value) {
        // 1.21.5 replaced ClickEvent's constructor with separate records. Fabric uses
        // intermediary names, NeoForge Mojang names. Never execute an invite on the server.
        try {
            ClickEvent event;
            if (ClickEvent.class.isInterface()) {
                boolean url = action == ClickEvent.Action.OPEN_URL;
                String nested = ClickEvent.class.getName().endsWith("class_2558")
                        ? (url ? "class_10608" : "class_10609") : (url ? "OpenUrl" : "RunCommand");
                var type = Class.forName(ClickEvent.class.getName() + "$" + nested);
                event = (ClickEvent) type.getConstructor(url ? URI.class : String.class)
                        .newInstance(url ? URI.create(value) : value);
            } else {
                event = ClickEvent.class.getConstructor(ClickEvent.Action.class, String.class).newInstance(action, value);
            }
            return Component.literal(label).withStyle(style -> style.withClickEvent(event));
        } catch (ReflectiveOperationException | LinkageError incompatible) {
            return Component.literal(label.contains(value) ? label : label + " " + value);
        }
    }
}
