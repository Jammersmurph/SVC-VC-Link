package org.createvc.voicebridge;

import de.maxhenkel.voicechat.api.*;
import de.maxhenkel.voicechat.api.audiolistener.PlayerAudioListener;
import de.maxhenkel.voicechat.api.audiosender.AudioSender;
import de.maxhenkel.voicechat.api.opus.*;
import de.maxhenkel.voicechat.api.packets.*;
import org.createvc.voicebridge.DiscordPresenceTracker.Platform;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.*;

import static org.junit.jupiter.api.Assertions.*;

class PersonalSessionTest {
    @SuppressWarnings("unchecked")
    private static <T> T stub(Class<T> type, BiFunction<String,Object[],Object> methods) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class[]{type},
                (proxy, method, args) -> methods.apply(method.getName(), args)));
    }

    public static class Protected implements Group {
        public Protected getGroup() { return this; }
        public String getPassword() { return "test pass"; }
        public boolean hasPassword() { return true; }
        public UUID getId() { return null; }
        public String getName() { return "example"; }
        public boolean isPersistent() { return true; }
        public boolean isHidden() { return false; }
        public Type getType() { return Type.NORMAL; }
    }

    @Test void protectedGroupsFailClosed() {
        var group = new Protected();
        assertFalse(PlayerCommands.accepts(group, null));
        assertFalse(PlayerCommands.accepts(group, "incorrect"));
        assertTrue(PlayerCommands.accepts(group, "test pass"));
        assertFalse(PlayerCommands.accepts(stub(Group.class, (method,args) -> true), "test pass"));
    }

    private Position position(double x) {
        return stub(Position.class, (method,args) -> method.equals("getX") ? x : 0d);
    }

    @Test void proximityFallsOffToSilenceAtRange() {
        assertEquals(1, PersonalSession.gain(position(0),position(0),10));
        assertEquals(0.5, PersonalSession.gain(position(0),position(5),10));
        assertEquals(0, PersonalSession.gain(position(0),position(11),10));
    }

    @Test @SuppressWarnings("unchecked")
    void personalVoiceUsesOneAccountAndReleasesBothSvcRegistrations() throws Exception {
        var player = UUID.randomUUID();
        var sessions = new PersonalSessions();
        var connected = new AtomicBoolean();
        var sent = new AtomicInteger();
        var whisper = new AtomicBoolean();
        var removed = new HashSet<String>();
        var packets = new AtomicReference<Consumer<SoundPacket>>();
        var output = new LinkedBlockingQueue<byte[]>();
        var svcPlayer = stub(ServerPlayer.class, (method,args) -> player);
        var connection = stub(VoicechatConnection.class, (method,args) -> switch (method) {
            case "getPlayer" -> svcPlayer;
            case "setConnected" -> { connected.set((boolean)args[0]); yield null; }
            default -> false;
        });
        var sender = stub(AudioSender.class, (method,args) -> switch (method) {
            case "send" -> { sent.incrementAndGet(); yield true; }
            case "whispering" -> { whisper.set((boolean)args[0]); yield null; }
            case "isWhispering" -> whisper.get();
            default -> true;
        });
        var builder = new AtomicReference<PlayerAudioListener.Builder>();
        builder.set(stub(PlayerAudioListener.Builder.class, (method,args) -> {
            if (method.equals("build")) return stub(PlayerAudioListener.class, (m,a) -> null);
            if (method.equals("setPacketListener")) packets.set((Consumer<SoundPacket>)args[0]);
            return builder.get();
        }));
        var api = stub(VoicechatServerApi.class, (method,args) -> switch (method) {
            case "playerAudioListenerBuilder" -> builder.get();
            case "createAudioSender" -> sender;
            case "getConnectionOf" -> connection;
            case "createEncoder" -> stub(OpusEncoder.class, (m,a) -> new byte[]{42});
            case "createDecoder" -> stub(OpusDecoder.class, (m,a) -> new short[960]);
            case "unregisterAudioListener", "unregisterAudioSender" -> removed.add(method);
            default -> true;
        });
        var session = new PersonalSession(sessions, api, connection, "Steve", Platform.DISCORD, "123", output::add);
        sessions.add(session);
        try {
            assertTrue(connected.get());
            assertEquals(session.room, sessions.members(Platform.DISCORD).get(player));
            assertFalse(sessions.members(Platform.FLUXER).containsKey(player));
            assertTrue(session.toggle());
            assertFalse(session.toggle());
            byte[] pcm = new byte[3840];
            pcm[0] = 100;
            session.discord("456", pcm);
            assertEquals(0, sent.get());
            session.discord("123", pcm);
            assertEquals(1, sent.get());
            var speaker = UUID.randomUUID();
            packets.get().accept(stub(StaticSoundPacket.class, (method,args) ->
                    method.equals("getSender") ? speaker : new byte[]{1}));
            assertArrayEquals(new byte[]{42}, output.poll(2, TimeUnit.SECONDS));
        } finally { sessions.stop(session); }
        assertFalse(connected.get());
        assertEquals(Set.of("unregisterAudioListener", "unregisterAudioSender"), removed);
        assertNull(sessions.room(session.room));
    }
}
