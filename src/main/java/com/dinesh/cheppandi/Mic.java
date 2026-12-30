package com.dinesh.cheppandi;

import android.annotation.SuppressLint;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.util.Log;

import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

/** Reads the TV microphone in short pieces on its own thread. */
final class Mic {

    interface Listener {
        /** The level is 0 for silence and 1 for loud speech. */
        void onSound(byte[] pcm, float level);
    }

    static final int RATE = 16_000;
    private static final String TAG = "CheppandiMic";
    static final int PIECE_BYTES = RATE * 2 / 20;
    private static final int BUFFER_BYTES = PIECE_BYTES * 10;
    private static final float LOUD = 6000f;

    /** Recorded speech that takes the place of the room sound. Only the debug build fills it. */
    static final Queue<byte[]> TEST_SOUND = new ConcurrentLinkedQueue<>();

    private final Listener listener;
    private volatile boolean running;

    Mic(Listener listener) {
        this.listener = listener;
    }

    void start() {
        running = true;
        new Thread(this::run, "mic").start();
    }

    void stop() {
        running = false;
    }

    @SuppressLint("MissingPermission") // TalkActivity checks it before start().
    private void run() {
        AudioRecord record = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, BUFFER_BYTES);
        try {
            if (record.getState() != AudioRecord.STATE_INITIALIZED) {
                Log.w(TAG, "The microphone is not available");
                return;
            }
            record.startRecording();
            byte[] piece = new byte[PIECE_BYTES];
            while (running) {
                int count = record.read(piece, 0, piece.length);
                if (count < 0) {
                    Log.w(TAG, "The microphone stopped: " + count);
                    return;
                }
                if (count < piece.length) continue;
                byte[] test = TEST_SOUND.poll();
                byte[] sound = test == null ? piece.clone() : test;
                listener.onSound(sound, level(sound));
            }
        } finally {
            record.release();
        }
    }

    private static float level(byte[] pcm) {
        double sum = 0;
        for (int i = 0; i < pcm.length; i += 2) {
            int sample = (pcm[i + 1] << 8) | (pcm[i] & 0xFF);
            sum += (double) sample * sample;
        }
        return Math.min(1f, (float) Math.sqrt(sum / (pcm.length / 2.0)) / LOUD);
    }
}
