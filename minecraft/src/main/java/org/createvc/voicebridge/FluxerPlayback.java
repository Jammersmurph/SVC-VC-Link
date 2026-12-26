package org.createvc.voicebridge;

import com.sun.jna.ptr.PointerByReference;
import de.maxhenkel.voicechat.api.audiochannel.StaticAudioChannel;
import de.maxhenkel.voicechat.api.opus.OpusEncoder;
import tomp2p.opuswrapper.Opus;

import java.nio.IntBuffer;
import java.nio.ShortBuffer;
import java.util.concurrent.TimeUnit;

/** One LiveKit speaker's variable-duration Opus stream, converted to SVC's 48 kHz mono frames. */
final class FluxerPlayback implements AutoCloseable {
    private static final long PAUSE = TimeUnit.MILLISECONDS.toNanos(200);
    private final ShortBuffer pcm = ShortBuffer.allocate(5760); // Maximum Opus packet: 120 ms
    private final short[] frame = new short[960];
    private final PointerByReference decoder;
    private final OpusEncoder encoder;
    final StaticAudioChannel channel;
    private int filled;
    private long lastSound;
    private long lastPacket;
    private boolean talking, closed;

    FluxerPlayback(StaticAudioChannel channel, OpusEncoder encoder) {
        this.channel = channel;
        this.encoder = encoder;
        channel.setBypassGroupIsolation(true);
        var error = IntBuffer.allocate(1);
        decoder = Opus.INSTANCE.opus_decoder_create(48000, 1, error);
        if (decoder == null || error.get(0) != 0) {
            encoder.close();
            throw new IllegalStateException("Fluxer Opus decoder unavailable");
        }
    }

    /** Negative means malformed input. Otherwise return the number of submitted speech frames. */
    int accept(byte[] packet, int length, long now) {
        if (now - lastPacket >= PAUSE) finish();
        lastPacket = now;
        int samples = Opus.INSTANCE.opus_decode(decoder, packet, length, pcm, pcm.capacity(), 0);
        if (samples <= 0) return -1;
        int sent = 0;
        for (int offset = 0; offset < samples;) {
            int count = Math.min(samples - offset, frame.length - filled);
            pcm.get(offset, frame, filled, count);
            filled += count;
            offset += count;
            if (filled < frame.length) continue;
            filled = 0;
            int peak = 0;
            for (short sample : frame) peak = Math.max(peak, Math.abs((int) sample));
            // LiveKit can keep sending silence even when the speaker is muted.
            if (peak < 32) continue;
            byte[] encoded = encoder.encode(frame);
            if (encoded == null || encoded.length == 0) throw new IllegalStateException("Empty SVC frame");
            channel.send(encoded);
            talking = true;
            lastSound = now;
            sent++;
        }
        return sent;
    }

    void flushIfIdle(long now) {
        if (talking && now - lastSound >= PAUSE) finish();
    }

    void finish() {
        filled = 0;
        if (!talking) return;
        talking = false;
        if (!channel.isClosed()) channel.flush();
        encoder.resetState();
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        try {
            finish();
            channel.clearTargets();
        } finally {
            Opus.INSTANCE.opus_decoder_destroy(decoder);
            encoder.close();
        }
    }
}
