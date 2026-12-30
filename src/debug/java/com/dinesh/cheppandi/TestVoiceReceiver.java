package com.dinesh.cheppandi;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;

/** Debug build only. Speaks a recorded sentence into the app without any sound in the room. */
public final class TestVoiceReceiver extends BroadcastReceiver {

    private static final String EXTRA_FILE = "file";

    @Override
    public void onReceive(Context context, Intent intent) {
        File file = new File(context.getFilesDir(), new File(intent.getStringExtra(EXTRA_FILE)).getName());
        try {
            byte[] pcm = Files.readAllBytes(file.toPath());
            for (int start = 0; start < pcm.length; start += Mic.PIECE_BYTES) {
                Mic.TEST_SOUND.add(Arrays.copyOfRange(pcm, start, start + Mic.PIECE_BYTES));
            }
        } catch (IOException e) {
            Log.w("Cheppandi", "No test sentence", e);
        }
    }
}
