package com.dinesh.cheppandi;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;

/** Plays the TV's voice and reports when the last word is out, so that the mic never hears the TV itself. */
final class Speaker {

    private static final int RATE = 24_000;
    private static final int BYTES_PER_MS = RATE * 2 / 1000;
    /** Held back at the start of a reply, so that a Wi-Fi delay does not cut a word in two. */
    private static final int START_MS = 200;
    private static final int BUFFER_MS = 600;
    /** Sound still leaves the TV speaker for a moment after Android has played it. */
    private static final int TAIL_MS = 250;

    private final BlockingQueue<Runnable> work = new LinkedBlockingQueue<>();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AudioTrack track;
    private final Thread thread = new Thread(this::run, "speaker");
    private volatile int turn;
    private volatile boolean released;

    Speaker() {
        track = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build())
                .setAudioFormat(new AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build())
                .setBufferSizeInBytes(BUFFER_MS * BYTES_PER_MS)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            track.setStartThresholdInFrames(START_MS * RATE / 1000);
        }
        track.play();
        thread.start();
    }

    void play(byte[] pcm) {
        int current = turn;
        work.add(() -> write(pcm, current));
    }

    /** Calls back on the main thread when everything given to {@link #play} has been heard. */
    void whenDone(Runnable done) {
        int current = turn;
        work.add(() -> {
            // This write returns only when the speech before the silence has left the buffer.
            write(new byte[track.getBufferSizeInFrames() * 2], current);
            main.postDelayed(() -> {
                if (current == turn && !released) done.run();
            }, TAIL_MS);
        });
    }

    /** Stops at once and forgets what was still to be said. */
    void stop() {
        turn++;
        work.clear();
        track.pause();
        track.flush();
        track.play();
    }

    void release() {
        turn++;
        track.pause();
        track.flush();
        // The thread releases the track as soon as it stops, so the track must not be used after this.
        released = true;
        thread.interrupt();
    }

    private void write(byte[] pcm, int wantedTurn) {
        int offset = 0;
        while (offset < pcm.length && wantedTurn == turn) {
            int count = track.write(pcm, offset, pcm.length - offset, AudioTrack.WRITE_BLOCKING);
            if (count < 0) return;
            offset += count;
        }
    }

    private void run() {
        try {
            while (!released) work.take().run();
        } catch (InterruptedException e) {
            // release() was called.
        } finally {
            track.release();
        }
    }
}
