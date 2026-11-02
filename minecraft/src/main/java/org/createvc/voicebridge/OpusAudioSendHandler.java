package org.createvc.voicebridge;

import net.dv8tion.jda.api.audio.AudioSendHandler;

import java.nio.ByteBuffer;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.atomic.LongAdder;

/**
 * Bounded, non-blocking queue for pre-encoded 20 ms Opus frames from Simple Voice Chat.
 * Frames are dropped when the queue is full rather than blocking a voice/network thread.
 */
public final class OpusAudioSendHandler implements AudioSendHandler {
    private static final int QUEUE_CAPACITY = 10;
    private final ArrayBlockingQueue<byte[]> frames = new ArrayBlockingQueue<>(QUEUE_CAPACITY);
    private final LongAdder droppedFrames = new LongAdder();
    private final LongAdder receivedFrames = new LongAdder();
    private final LongAdder sentFrames = new LongAdder();

    public void offer(byte[] opusFrame) {
        if (opusFrame == null || opusFrame.length == 0) return;
        byte[] copy = opusFrame.clone();
        receivedFrames.increment();
        if (!frames.offer(copy)) {
            frames.poll();
            if (!frames.offer(copy)) droppedFrames.increment();
            else droppedFrames.increment();
        }
    }

    @Override
    public boolean canProvide() {
        return !frames.isEmpty();
    }

    @Override
    public ByteBuffer provide20MsAudio() {
        byte[] frame = frames.poll();
        if (frame != null) sentFrames.increment();
        return frame == null ? null : ByteBuffer.wrap(frame);
    }

    @Override
    public boolean isOpus() {
        return true;
    }

    public int queuedFrames() {
        return frames.size();
    }

    public long receivedFrames() { return receivedFrames.sum(); }

    public long sentFrames() { return sentFrames.sum(); }

    public long droppedFrames() {
        return droppedFrames.sum();
    }

    public void clear() {
        frames.clear();
    }
}
