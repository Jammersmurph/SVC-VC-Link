package org.createvc.voicebridge;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.UUID;

/** Version-specific adapter to SVC's existing client packet types; no new client payload registration. */
final class SvcVirtualMembers {
    private final Constructor<?> stateConstructor;
    private final Constructor<?> updateConstructor;
    private final Constructor<?> removeConstructor;
    private final Method setGroup;
    private final Method send;
    private final Object voiceEvents;
    private final Method compatible;

    SvcVirtualMembers() throws ReflectiveOperationException {
        Class<?> state = Class.forName("de.maxhenkel.voicechat.voice.common.PlayerState");
        Class<?> packet = Class.forName("de.maxhenkel.voicechat.net.Packet");
        stateConstructor = state.getConstructor(UUID.class, String.class, boolean.class, boolean.class);
        setGroup = state.getMethod("setGroup", UUID.class);
        updateConstructor = Class.forName("de.maxhenkel.voicechat.net.PlayerStatePacket").getConstructor(state);
        removeConstructor = Class.forName("de.maxhenkel.voicechat.net.RemovePlayerStatePacket").getConstructor(UUID.class);
        send = Class.forName("de.maxhenkel.voicechat.net.NetManager").getMethod("sendToClient", ServerPlatform.RECIPIENT, packet);
        voiceEvents = Class.forName("de.maxhenkel.voicechat.Voicechat").getField("SERVER").get(null);
        compatible = voiceEvents.getClass().getMethod("isCompatible", ServerPlatform.RECIPIENT);
    }

    boolean canSend(Object recipient) throws ReflectiveOperationException {
        return (Boolean) compatible.invoke(voiceEvents, recipient);
    }

    void upsert(Object recipient, VirtualDiscordRoster.Entry member) throws ReflectiveOperationException {
        Object state = stateConstructor.newInstance(member.id(), member.name(), false, false);
        setGroup.invoke(state, member.groupId());
        send.invoke(null, recipient, updateConstructor.newInstance(state));
    }

    void remove(Object recipient, UUID memberId) throws ReflectiveOperationException {
        send.invoke(null, recipient, removeConstructor.newInstance(memberId));
    }
}
