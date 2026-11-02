package org.createvc.voicebridge;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class StereoPcmConverterTest {
    @Test
    void downmixesBigEndianStereoSamplesToMono() {
        byte[] pcm = new byte[3840];
        // First sample: left=1000, right=3000 -> 2000.
        pcm[0] = 0x03; pcm[1] = (byte) 0xE8;
        pcm[2] = 0x0B; pcm[3] = (byte) 0xB8;
        // Second sample: left=-2000, right=0 -> -1000.
        pcm[4] = (byte) 0xF8; pcm[5] = 0x30;

        short[] mono = StereoPcmConverter.downmix(pcm);
        assertNotNull(mono);
        assertEquals(960, mono.length);
        assertEquals(2000, mono[0]);
        assertEquals(-1000, mono[1]);
        assertEquals(0, mono[2]);
    }

    @Test
    void rejectsFramesThatAreNotTwentyMillisecondsOfStereoPcm() {
        assertNull(StereoPcmConverter.downmix(null));
        assertNull(StereoPcmConverter.downmix(new byte[1920]));
        assertNull(StereoPcmConverter.downmix(new byte[3841]));
    }
}
