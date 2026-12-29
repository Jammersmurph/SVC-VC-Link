package org.createvc.voicebridge;

import de.maxhenkel.voicechat.api.audiochannel.StaticAudioChannel;
import de.maxhenkel.voicechat.api.opus.OpusEncoder;
import org.junit.jupiter.api.Test;
import tomp2p.opuswrapper.Opus;

import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.nio.ShortBuffer;
import java.util.ArrayList;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class FluxerPlaybackTest {
    @Test void stereoPacketsAreReframedForSvcAndFlushedWhenSpeechStops() {
        OpusRuntime.ensureDecoderAvailable();
        var events = new ArrayList<String>();
        var channel = (StaticAudioChannel) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class[]{StaticAudioChannel.class}, (proxy, method, args) -> {
                    events.add(method.getName());
                    return method.getName().equals("isClosed") ? false : null;
                });
        var output = new OpusEncoder() {
            public byte[] encode(short[] frame) {
                assertEquals(960, frame.length);
                int peak = 0;
                for (short sample : frame) peak = Math.max(peak, Math.abs((int) sample));
                assertTrue(peak > 1000);
                return new byte[]{1};
            }
            public boolean isClosed() { return false; }
            public void resetState() { events.add("reset"); }
            public void close() { events.add("close"); }
        };
        var input = Opus.INSTANCE.opus_encoder_create(48000, 2, 2048, IntBuffer.allocate(1));
        assertNotNull(input);
        try (var playback = new FluxerPlayback(new SvcOutput(null, null, channel), output)) {
            byte[] silence = {(byte)0xf8, (byte)0xff, (byte)0xfe};
            assertEquals(0, playback.accept(silence, silence.length, 0));
            int sent = 0;
            for (int samples : List.of(480, 480, 1920, 2880)) {
                var pcm = ShortBuffer.allocate(samples * 2);
                for (int i = 0; i < samples; i++) pcm.put((short)(9000 * Math.sin(i * 0.07))).put((short)0);
                var payload = ByteBuffer.allocate(1500);
                int n = Opus.INSTANCE.opus_encode(input, pcm.flip(), samples, payload, payload.capacity());
                assertTrue(n > 0);
                sent += playback.accept(payload.array(), n, 1);
            }
            assertEquals(6, sent);
            assertEquals(-1, playback.accept(new byte[]{3, 0}, 2, 2));
            playback.flushIfIdle(300_000_000);
            playback.flushIfIdle(400_000_000);
        } finally {
            Opus.INSTANCE.opus_encoder_destroy(input);
        }
        assertEquals(6, events.stream().filter("send"::equals).count());
        assertEquals(1, events.stream().filter("flush"::equals).count());
        assertEquals("close", events.getLast());
    }
}
