package org.createvc.voicebridge;

import de.maxhenkel.voicechat.api.*;
import de.maxhenkel.voicechat.api.audiolistener.AudioListener;
import de.maxhenkel.voicechat.api.audiosender.AudioSender;
import de.maxhenkel.voicechat.api.opus.OpusDecoder;
import de.maxhenkel.voicechat.api.opus.OpusEncoder;
import de.maxhenkel.voicechat.api.packets.*;
import org.createvc.voicebridge.DiscordPresenceTracker.Platform;

import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/** One unmodded Minecraft player's microphone and mix of sounds addressed to that player. */
final class PersonalSession implements AutoCloseable {
    final UUID player, room = UUID.randomUUID();
    final Platform platform;
    final String account, name;
    long waitingSince = System.nanoTime();
    private final VoicechatServerApi api;
    private final VoicechatConnection connection;
    private final AudioSender sender;
    private final AudioListener listener;
    private final ScheduledExecutorService clock;
    private final Map<UUID,Source> sources = new HashMap<>();
    private OpusEncoder mixEncoder, micEncoder;
    private FluxerPlayback playback;
    private long lastMic;
    private volatile boolean closed;
    private final PersonalSessions sessions;
    volatile boolean ready, failed;

    private static final class Source {
        final OpusDecoder decoder;
        final Deque<short[]> frames = new ArrayDeque<>();
        long last;
        Source(OpusDecoder decoder) { this.decoder = decoder; }
    }

    PersonalSession(PersonalSessions sessions, VoicechatServerApi api, VoicechatConnection connection, String playerName, Platform platform,
                    String account, Consumer<byte[]> output) {
        this.sessions = sessions;
        this.api = api;
        this.connection = connection;
        this.platform = platform;
        this.account = account;
        player = connection.getPlayer().getUuid();
        name = "Voice - " + playerName + " - " + room.toString().substring(0, 6);
        sender = api.createAudioSender(connection);
        listener = api.playerAudioListenerBuilder().setPlayer(player).setPacketListener(this::hear).build();
        if (sender == null || !api.registerAudioSender(sender)) throw new IllegalStateException();
        clock = Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().daemon().name("svc-personal-" + player).factory());
        try {
            if (!api.registerAudioListener(listener)) throw new IllegalStateException();
            mixEncoder = api.createEncoder();
            if (platform == Platform.FLUXER) playback = new FluxerPlayback(this::microphone, api.createEncoder());
            else micEncoder = api.createEncoder();
            connection.setConnected(true);
            clock.scheduleAtFixedRate(() -> {
                try {
                    byte[] frame = mix();
                    if (frame != null) output.accept(frame);
                } catch (RuntimeException | LinkageError failure) { failed = true; }
            }, 20, 20, TimeUnit.MILLISECONDS);
        } catch (RuntimeException | LinkageError failure) {
            close();
            throw failure;
        }
    }

    synchronized boolean toggle() {
        sender.whispering(!sender.isWhispering());
        return sender.isWhispering();
    }

    synchronized void discord(String user, byte[] pcm) {
        if (closed || micEncoder == null || !account.equals(user) || !DiscordAudioReceiveHandler.hasSpeech(pcm)) return;
        microphone(micEncoder.encode(StereoPcmConverter.downmix(pcm)));
    }

    synchronized void fluxer(String user, byte[] packet, int length) {
        if (!closed && playback != null && account.equals(user)) playback.accept(packet, length, System.nanoTime());
    }

    private void microphone(byte[] frame) {
        if (sender.send(frame)) lastMic = System.nanoTime();
        else failed = true;
    }

    static double gain(Position listener, Position source, double range) {
        if (source == null || range <= 0) return 0;
        double x = listener.getX()-source.getX(), y = listener.getY()-source.getY(), z = listener.getZ()-source.getZ();
        return Math.max(0, 1 - Math.sqrt(x*x + y*y + z*z) / range);
    }

    private void hear(SoundPacket packet) {
        // AudioSender.send can synchronously call other sessions' listeners. Never
        // take their microphone locks here, even when two players talk at once.
        UUID speaker = packet.getSender();
        if (closed || speaker == null || player.equals(speaker)) return;
        var otherSession = sessions.get(speaker);
        if (otherSession != null && otherSession.platform != platform) return;
        if (packet instanceof StaticSoundPacket && api.getConnectionOf(speaker) == null) return;
        byte[] data = packet.getOpusEncodedData();
        if (data == null || data.length == 0) return;
        double volume = 1;
        if (packet instanceof EntitySoundPacket entity) {
            var other = api.getConnectionOf(entity.getEntityUuid());
            if (other == null) return;
            double range = entity.getDistance();
            if (entity.isWhispering()) {
                var config = api.getServerConfig();
                range = config.getDouble("whisper_distance", range * config.getDouble("whisper_distance_multiplier", 0.5));
            }
            volume = gain(connection.getPlayer().getPosition(), other.getPlayer().getPosition(), range);
        } else if (packet instanceof LocationalSoundPacket location) {
            volume = gain(connection.getPlayer().getPosition(), location.getPosition(), location.getDistance());
        }
        if (volume <= 0) return;
        synchronized (sources) {
            if (closed) return;
            var source = sources.computeIfAbsent(speaker, ignored -> new Source(api.createDecoder()));
            short[] samples = source.decoder.decode(data);
            if (samples == null || samples.length != 960) return;
            for (int i = 0; i < samples.length; i++) samples[i] = (short)(samples[i] * volume);
            if (source.frames.size() >= 6) source.frames.removeFirst();
            source.frames.addLast(samples);
            source.last = System.nanoTime();
        }
    }

    private synchronized byte[] mix() {
        if (closed) return null;
        long now = System.nanoTime();
        if (playback != null) playback.flushIfIdle(now);
        if (lastMic != 0 && now - lastMic > 250_000_000L) {
            lastMic = 0;
            sender.reset();
            if (micEncoder != null) micEncoder.resetState();
        }
        synchronized (sources) { return mixSources(now); }
    }

    private byte[] mixSources(long now) {
        int[] sum = null;
        for (var it = sources.values().iterator(); it.hasNext();) {
            Source source = it.next();
            short[] frame = source.frames.pollFirst();
            if (frame != null) {
                if (sum == null) sum = new int[960];
                for (int i = 0; i < sum.length; i++) sum[i] += frame[i];
            } else if (now - source.last > 500_000_000L) {
                source.decoder.close();
                it.remove();
            }
        }
        if (sum == null) return null;
        short[] mixed = new short[960];
        for (int i = 0; i < mixed.length; i++) mixed[i] = (short)Math.clamp(sum[i], Short.MIN_VALUE, Short.MAX_VALUE);
        return mixEncoder.encode(mixed);
    }

    @Override public synchronized void close() {
        if (closed) return;
        closed = true;
        clock.shutdownNow();
        api.unregisterAudioListener(listener);
        if (sender.canSend()) sender.reset();
        api.unregisterAudioSender(sender);
        if (playback != null) playback.close();
        if (micEncoder != null) micEncoder.close();
        if (mixEncoder != null) mixEncoder.close();
        synchronized (sources) {
            sources.values().forEach(source -> source.decoder.close());
            sources.clear();
        }
        if (!connection.isInstalled()) connection.setConnected(false);
    }
}
