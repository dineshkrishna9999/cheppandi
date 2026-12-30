package com.dinesh.cheppandi;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;

/** Opens the talk screen from the remote button. Every other key passes through unchanged. */
public final class TalkButtonService extends AccessibilityService {

    private int talkKeyCode;

    @Override
    protected void onServiceConnected() {
        talkKeyCode = getResources().getInteger(R.integer.talk_key_code);
        // Pictures take seconds to make, so they have to be ready before the first press.
        new Thread(() -> MoviePictures.makeAll(this, Movies.find(this)), "movie-pictures").start();
    }

    @Override
    protected boolean onKeyEvent(KeyEvent event) {
        if (event.getKeyCode() != talkKeyCode) return false;
        if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
            startActivity(new Intent(this, TalkActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        }
        return true;
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
    }

    @Override
    public void onInterrupt() {
    }
}
