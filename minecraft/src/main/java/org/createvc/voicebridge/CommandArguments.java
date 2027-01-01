package org.createvc.voicebridge;

import com.mojang.brigadier.arguments.*;

/** Minecraft 26.4 requires serializable wrappers when synchronizing the command tree. */
final class CommandArguments {
    static final ArgumentType<String> STRING = argument("StringArgument", "string", StringArgumentType.string());
    static final ArgumentType<String> WORD = argument("StringArgument", "word", StringArgumentType.word());
    static final ArgumentType<String> TEXT = argument("StringArgument", "greedyString", StringArgumentType.greedyString());
    static final ArgumentType<Boolean> FLAG = argument("BooleanArgument", "bool", BoolArgumentType.bool());
    static final ArgumentType<Integer> POSITIVE = argument("IntegerArgument", "integer", IntegerArgumentType.integer(1));

    @SuppressWarnings("unchecked")
    private static <T> ArgumentType<T> argument(String type, String name, ArgumentType<T> fallback) {
        try {
            Class.forName("net.minecraft.commands.arguments.SerializableArgument");
            var owner = Class.forName("net.minecraft.commands.arguments." + type);
            return (ArgumentType<T>) (name.equals("integer") ? owner.getMethod(name, int.class).invoke(null, 1)
                    : owner.getMethod(name).invoke(null));
        } catch (ClassNotFoundException older) {
            return fallback;
        } catch (ReflectiveOperationException incompatible) {
            throw new IllegalStateException("Cannot build Minecraft command arguments", incompatible);
        }
    }
}
