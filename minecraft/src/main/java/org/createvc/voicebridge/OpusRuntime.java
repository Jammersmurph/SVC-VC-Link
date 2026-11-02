package org.createvc.voicebridge;

import club.minnced.opus.util.OpusLibrary;
import tomp2p.opuswrapper.Opus;

import java.io.IOException;
import java.nio.IntBuffer;
import java.nio.ShortBuffer;

/** Exercise the actual receive decoder, not merely native resource discovery. */
public final class OpusRuntime {
    public static void ensureDecoderAvailable() {
        try {
            OpusLibrary.loadFromJar();
        } catch (IOException exception) {
            throw new IllegalStateException("Packaged Opus native library could not be loaded");
        }
        IntBuffer error = IntBuffer.allocate(1);
        var decoder = Opus.INSTANCE.opus_decoder_create(48000, 2, error);
        if (decoder == null || error.get(0) != 0) throw new IllegalStateException("Could not create Discord Opus decoder");
        try {
            byte[] silence = {(byte) 0xF8, (byte) 0xFF, (byte) 0xFE};
            int samples = Opus.INSTANCE.opus_decode(decoder, silence, silence.length, ShortBuffer.allocate(1920), 960, 0);
            if (samples != 960) throw new IllegalStateException("Packaged Opus decoder did not decode a 20 ms frame");
        } finally {
            Opus.INSTANCE.opus_decoder_destroy(decoder);
        }
    }

    private OpusRuntime() {}
}
