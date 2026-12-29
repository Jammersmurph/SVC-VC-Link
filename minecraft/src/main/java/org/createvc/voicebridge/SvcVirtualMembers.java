package org.createvc.voicebridge;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.UUID;

/** Version-specific adapter to SVC's existing client packet types; no new client payload registration. */
final class SvcVirtualMembers {
    private final Constructor<?> stateConstructor;
    private final Constructor<?> updateConstructor;
    private final Constructor<?> removeConstructor;
    private final Method setGroup;
    private final MethodHandle send;
    private final Object voiceEvents;
    private final Method compatible;

    SvcVirtualMembers() throws ReflectiveOperationException {
        Class<?> state = Class.forName("de.maxhenkel.voicechat.voice.common.PlayerState");
        Class<?> packet = Class.forName("de.maxhenkel.voicechat.net.Packet");
        stateConstructor = state.getConstructor(UUID.class, String.class, boolean.class, boolean.class);
        setGroup = state.getMethod("setGroup", UUID.class);
        updateConstructor = Class.forName("de.maxhenkel.voicechat.net.PlayerStatePacket").getConstructor(state);
        Constructor<?> remove;
        try { remove = Class.forName("de.maxhenkel.voicechat.net.RemovePlayerStatePacket").getConstructor(UUID.class); }
        catch (ClassNotFoundException legacy) { remove = null; }
        removeConstructor = remove;
        // getMethod resolves unrelated client-only parameter types on some older SVC builds.
        send = MethodHandles.lookup().findStatic(Class.forName("de.maxhenkel.voicechat.net.NetManager"),
                "sendToClient", MethodType.methodType(void.class, ServerPlatform.RECIPIENT, packet));
        voiceEvents = Class.forName("de.maxhenkel.voicechat.Voicechat").getField("SERVER").get(null);
        compatible = voiceEvents.getClass().getMethod("isCompatible", ServerPlatform.RECIPIENT);
    }

    boolean canSend(Object recipient) throws ReflectiveOperationException {
        return (Boolean) compatible.invoke(voiceEvents, recipient);
    }

    void upsert(Object recipient, VirtualDiscordRoster.Entry member) throws ReflectiveOperationException {
        Object state = stateConstructor.newInstance(member.id(), member.name(), false, false);
        setGroup.invoke(state, member.groupId());
        sendPacket(recipient, updateConstructor.newInstance(state));
    }

    void remove(Object recipient, UUID memberId) throws ReflectiveOperationException {
        // SVC before 2.6 signals departure with a disconnected state without a group.
        Object packet = removeConstructor == null
                ? updateConstructor.newInstance(stateConstructor.newInstance(memberId, "", false, true))
                : removeConstructor.newInstance(memberId);
        sendPacket(recipient, packet);
    }

    private void sendPacket(Object recipient, Object packet) throws ReflectiveOperationException {
        try { send.invoke(recipient, packet); }
        catch (Error fatal) { throw fatal; }
        catch (Throwable failure) { throw new ReflectiveOperationException(failure); }
    }
}
