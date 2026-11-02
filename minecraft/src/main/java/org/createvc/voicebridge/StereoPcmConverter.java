package org.createvc.voicebridge;

/** Converts JDA's 48 kHz signed 16-bit big-endian stereo frames to mono SVC PCM. */
public final class StereoPcmConverter {
    private StereoPcmConverter() {}

    /** Returns one 20 ms, 48 kHz mono frame (960 samples), or null for an invalid frame. */
    public static short[] downmix(byte[] pcm) {
        if (pcm == null || pcm.length != 3840) return null;
        short[] mono = new short[960];
        for (int i = 0; i < mono.length; i++) {
            int offset = i * 4;
            short left = (short) (((pcm[offset] & 0xFF) << 8) | (pcm[offset + 1] & 0xFF));
            short right = (short) (((pcm[offset + 2] & 0xFF) << 8) | (pcm[offset + 3] & 0xFF));
            mono[i] = (short) (((int) left + (int) right) / 2);
        }
        return mono;
    }
}
