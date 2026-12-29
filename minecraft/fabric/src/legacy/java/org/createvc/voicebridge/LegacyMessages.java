package org.createvc.voicebridge;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;

final class LegacyMessages {
    static void reply(CommandSourceStack source, Component message) {
        source.sendSuccess(message, false);
    }
}
