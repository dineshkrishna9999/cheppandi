package com.dinesh.cheppandi;

import android.accessibilityservice.AccessibilityService;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.util.Log;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;

/** Opens the talk screen or the dish box from the remote. Every other key passes through unchanged. */
public final class TalkButtonService extends AccessibilityService {

    private static final String TAG = "Cheppandi";

    private int talkKeyCode;
    private int dishKeyCode;

    @Override
    protected void onServiceConnected() {
        talkKeyCode = getResources().getInteger(R.integer.talk_key_code);
        dishKeyCode = getResources().getInteger(R.integer.dish_key_code);
        // Pictures take seconds to make, so they have to be ready before the first press.
        new Thread(() -> MoviePictures.makeAll(this, Movies.find(this)), "movie-pictures").start();
    }

    @Override
    protected boolean onKeyEvent(KeyEvent event) {
        int keyCode = event.getKeyCode();
        // An unknown button also has code 0, which means "no dish button" in config.xml.
        if (keyCode == KeyEvent.KEYCODE_UNKNOWN) return false;
        if (keyCode != talkKeyCode && keyCode != dishKeyCode) return false;
        if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
            open(keyCode == talkKeyCode
                    ? new Intent(this, TalkActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    : DishBox.intent(this));
        }
        return true;
    }

    private void open(Intent intent) {
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException | SecurityException e) {
            // A crash here would also switch off the talk button.
            Log.w(TAG, "Could not open " + intent, e);
        }
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
    }

    @Override
    public void onInterrupt() {
    }
}
