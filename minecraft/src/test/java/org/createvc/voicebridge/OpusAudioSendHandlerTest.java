package org.createvc.voicebridge;

import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;

import static org.junit.jupiter.api.Assertions.*;

class OpusAudioSendHandlerTest {
    @Test
    void sendsPreEncodedOpusFramesInOrder() {
        OpusAudioSendHandler handler = new OpusAudioSendHandler();
        handler.offer(new byte[]{1, 2, 3});

        assertTrue(handler.isOpus());
        assertTrue(handler.canProvide());
        ByteBuffer frame = handler.provide20MsAudio();
        assertNotNull(frame);
        assertArrayEquals(new byte[]{1, 2, 3}, frame.array());
        assertFalse(handler.canProvide());
    }

    @Test
    void dropsOldestFrameInsteadOfGrowingQueueOrBlocking() {
        OpusAudioSendHandler handler = new OpusAudioSendHandler();
        for (int i = 0; i < 11; i++) handler.offer(new byte[]{(byte) i});

        assertEquals(10, handler.queuedFrames());
        assertEquals(1L, handler.droppedFrames());
        assertEquals(11L, handler.receivedFrames());
        assertEquals((byte) 1, handler.provide20MsAudio().get());
        assertEquals((byte) 2, handler.provide20MsAudio().get());
        for (int expected = 3; expected <= 10; expected++) {
            assertEquals((byte) expected, handler.provide20MsAudio().get());
        }
        assertEquals(10L, handler.sentFrames());
    }

    @Test
    void clearDiscardsQueuedFrames() {
        OpusAudioSendHandler handler = new OpusAudioSendHandler();
        handler.offer(new byte[]{42});
        handler.clear();

        assertEquals(0, handler.queuedFrames());
        assertFalse(handler.canProvide());
    }
}
