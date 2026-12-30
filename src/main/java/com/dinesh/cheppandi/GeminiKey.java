package com.dinesh.cheppandi;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * The person's own Gemini key. Setup copies it over ADB into the app's folder on shared storage. The first
 * talk moves it to private storage, where no other app and no USB connection can read it.
 */
final class GeminiKey {

    private static final String TAG = "CheppandiKey";
    private static final String FILE = "gemini-key.txt";

    private GeminiKey() {
    }

    /** Empty when the app is not set up yet. */
    static String read(Context context) {
        File saved = new File(context.getFilesDir(), FILE);
        File delivered = new File(context.getExternalFilesDir(null), FILE);
        try {
            if (delivered.exists()) {
                Files.write(saved.toPath(), Files.readAllBytes(delivered.toPath()));
                Files.delete(delivered.toPath());
            }
        } catch (IOException e) {
            Log.w(TAG, "Could not move the key to private storage", e);
        }
        try {
            return saved.exists()
                    ? new String(Files.readAllBytes(saved.toPath()), StandardCharsets.UTF_8).trim() : "";
        } catch (IOException e) {
            Log.w(TAG, "Could not read the key", e);
            return "";
        }
    }
}
