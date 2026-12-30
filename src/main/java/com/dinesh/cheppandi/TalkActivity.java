package com.dinesh.cheppandi;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RawRes;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.stream.Collectors;

/**
 * The talk screen. It greets at once from a recording while Gemini connects, then listens and speaks in
 * turns. The movie cards also work with the remote, with or without internet.
 */
public final class TalkActivity extends Activity implements LiveTalk.Listener {

    private static final String TAG = "Cheppandi";
    private static final String TOOL_MOVIE = "play_movie";
    private static final String TOOL_YOUTUBE = "play_on_youtube";
    private static final String TOOL_DISH = "open_dish";
    private static final String TOOL_CLOSE = "close";
    private static final String NOTE_NO_ANSWER = "[They have not answered. Ask one short question: a movie, or songs?]";
    private static final String YOUTUBE_SEARCH = "https://www.youtube.com/results";
    private static final long ANSWER_MS = 8_000;
    /** Someone who uses the remote is reading the cards and must not be hurried. */
    private static final long REMOTE_MS = 60_000;
    /** The last words of a reply can arrive after the tool call. */
    private static final long LAST_WORDS_MS = 500;
    /** The greeting covers this wait. After it, the talk starts with the movies known so far. */
    private static final long NEW_MOVIES_MS = 2_000;
    private static final float FOCUS_SCALE = 1.08f;
    private static final long FOCUS_MS = 120;
    private static final byte[] SILENCE = new byte[Mic.PIECE_BYTES];

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable noAnswer = this::onNoAnswer;
    private final Runnable startTalk = this::startTalk;
    private Runnable lastAction = () -> { };
    private List<Movie> movies = List.of();
    private VoiceOrbView orb;
    private TextView status;
    private TextView caption;
    @Nullable
    private Speaker speaker;
    @Nullable
    private Mic mic;
    @Nullable
    private volatile LiveTalk live;
    private volatile boolean listening;
    private boolean offline;
    private boolean checkingMovies;
    private boolean usingBackup;
    /** Gemini is still sending the current reply. */
    private boolean replyOpen;
    /** The person cut the current reply short, so the rest of it is not played. */
    private boolean skipReply;
    /** A tool was called. Its action runs after the last word, and then the talk is over. */
    private boolean ending;
    private boolean askedAgain;

    @Override
    protected void onCreate(@Nullable Bundle state) {
        super.onCreate(state);
        String[] missing = missingPermissions();
        if (missing.length > 0) {
            requestPermissions(missing, 0);
            return;
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(R.layout.activity_talk);
        orb = findViewById(R.id.orb);
        status = findViewById(R.id.status);
        caption = findViewById(R.id.caption);
        silenceOtherApps();
        movies = Movies.find(this);
        showMovies();
        speaker = new Speaker();
        mic = new Mic(this::onSound);
        mic.start();
        greet();
    }

    private String[] missingPermissions() {
        String storage = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                ? Manifest.permission.READ_MEDIA_VIDEO : Manifest.permission.READ_EXTERNAL_STORAGE;
        return List.of(Manifest.permission.RECORD_AUDIO, storage).stream()
                .filter(name -> checkSelfPermission(name) != PackageManager.PERMISSION_GRANTED)
                .toArray(String[]::new);
    }

    @Override
    public void onRequestPermissionsResult(int code, @NonNull String[] names, @NonNull int[] results) {
        if (missingPermissions().length == 0) recreate();
        else finish();
    }

    /** The talk button again: stop talking and listen, or try the internet again. */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (speaker == null || ending) return;
        speaker.stop();
        if (offline) {
            greet();
            return;
        }
        skipReply = replyOpen;
        listen();
    }

    private void greet() {
        offline = false;
        askedAgain = false;
        showSpeaking();
        caption.setText(R.string.greeting);
        speaker.play(recording(R.raw.greeting));
        speaker.whenDone(this::listen);
        checkingMovies = true;
        Movies.checkForNew(this, () -> handler.post(startTalk));
        handler.postDelayed(startTalk, NEW_MOVIES_MS);
    }

    /** Gemini gets the list of movies only once, at the start, so the list has to be complete by then. */
    private void startTalk() {
        if (!checkingMovies || isFinishing()) return;
        checkingMovies = false;
        List<Movie> found = Movies.find(this);
        if (!found.equals(movies)) {
            movies = found;
            showMovies();
        }
        usingBackup = false;
        connect(R.string.live_model);
    }

    private void connect(int model) {
        String key = GeminiKey.read(this);
        if (key.isEmpty()) {
            stopTalking(getString(R.string.status_no_key), "");
            return;
        }
        try {
            JSONObject setup = LiveTalk.setup(getString(model), getString(R.string.live_voice),
                    getString(R.string.live_language), prompt(), new JSONArray(asset("tools.json")));
            live = new LiveTalk(key, setup, this);
        } catch (JSONException e) {
            throw new IllegalStateException("tools.json is not valid", e);
        }
    }

    private String prompt() {
        String list = movies.stream().map(movie -> movie.number() + ": " + movie.name())
                .collect(Collectors.joining("\n"));
        return asset("prompt.txt").replace("{movies}", list.isEmpty() ? "(there are no movies)" : list);
    }

    // Turns

    private void listen() {
        if (offline || ending) return;
        listening = true;
        orb.setColor(getColor(R.color.listening));
        status.setText(R.string.status_listening);
        waitFor(ANSWER_MS);
        debug("listening");
    }

    private void showSpeaking() {
        listening = false;
        handler.removeCallbacks(noAnswer);
        orb.setLevel(0);
        orb.setColor(getColor(R.color.speaking));
        status.setText(R.string.status_speaking);
    }

    private void waitFor(long time) {
        handler.removeCallbacks(noAnswer);
        handler.postDelayed(noAnswer, time);
    }

    private void onNoAnswer() {
        LiveTalk talk = live;
        if (offline || askedAgain || talk == null) {
            finish();
            return;
        }
        askedAgain = true;
        talk.sendNote(NOTE_NO_ANSWER);
        waitFor(ANSWER_MS);
    }

    @Override
    public void onUserInteraction() {
        if (listening || offline) waitFor(REMOTE_MS);
    }

    /** Runs on the mic thread. Gemini always gets a steady stream, but never the TV's own voice. */
    private void onSound(byte[] pcm, float level) {
        LiveTalk talk = live;
        if (listening) {
            orb.setLevel(level);
            if (talk != null) talk.sendSound(pcm);
        } else if (talk != null && talk.isReady()) {
            talk.sendSound(SILENCE);
        }
    }

    // Gemini

    @Override
    public void onHeard(String text) {
        debug("heard: " + text);
        askedAgain = false;
        if (listening) waitFor(ANSWER_MS);
    }

    @Override
    public void onVoice(byte[] pcm) {
        if (!startReply()) return;
        speaker.play(pcm);
        if (ending) actAfterLastWords();
    }

    @Override
    public void onSaid(String text) {
        debug("said: " + text);
        if (startReply()) caption.append(text);
    }

    /** Returns false when this part of the reply must not be used. */
    private boolean startReply() {
        if (skipReply) return false;
        if (!replyOpen && !ending) {
            replyOpen = true;
            caption.setText("");
            showSpeaking();
        }
        return true;
    }

    @Override
    public void onTurnDone() {
        boolean played = replyOpen && !skipReply;
        replyOpen = false;
        skipReply = false;
        if (played && !ending) speaker.whenDone(this::listen);
    }

    @Override
    public void onTool(String name, JSONObject arguments) {
        debug("tool: " + name + " " + arguments);
        if (ending || skipReply) return;
        ending = true;
        showSpeaking();
        lastAction = () -> speaker.whenDone(() -> act(name, arguments));
        actAfterLastWords();
    }

    private void actAfterLastWords() {
        handler.removeCallbacks(lastAction);
        handler.postDelayed(lastAction, LAST_WORDS_MS);
    }

    @Override
    public void onLost(boolean refused) {
        if (ending) return;
        if (refused && !usingBackup) {
            usingBackup = true;
            connect(R.string.live_model_backup);
            return;
        }
        if (refused) {
            stopTalking("", getString(movies.isEmpty() ? R.string.cannot_talk_no_movies : R.string.cannot_talk));
            return;
        }
        stopTalking(getString(R.string.status_offline),
                getString(movies.isEmpty() ? R.string.offline_no_movies : R.string.offline));
        if (!movies.isEmpty()) speaker.play(recording(R.raw.offline));
    }

    /** Only the movie cards work from here on, until the talk button is pressed again. */
    private void stopTalking(String statusText, String captionText) {
        live = null;
        offline = true;
        replyOpen = false;
        skipReply = false;
        showSpeaking();
        orb.setColor(getColor(R.color.offline));
        status.setText(statusText);
        caption.setText(captionText);
        waitFor(REMOTE_MS);
    }

    // Actions

    private void act(String name, JSONObject arguments) {
        switch (name) {
            case TOOL_MOVIE -> playNumber(arguments.optInt("id"));
            case TOOL_YOUTUBE -> open(new Intent(Intent.ACTION_VIEW, Uri.parse(YOUTUBE_SEARCH).buildUpon()
                    .appendQueryParameter("search_query", arguments.optString("query")).build()),
                    R.string.youtube_package);
            case TOOL_DISH -> open(DishBox.intent(this), R.string.live_tv_package);
            case TOOL_CLOSE -> finish();
            default -> couldNotOpen();
        }
    }

    private void playNumber(int number) {
        for (Movie movie : movies) {
            if (movie.number() != number) continue;
            play(movie);
            return;
        }
        couldNotOpen();
    }

    private void play(Movie movie) {
        startActivity(PlayerActivity.intent(this, movie).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        finish();
    }

    /** Uses the app from config.xml, or any other app that can open it. */
    private void open(Intent intent, int packageName) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).setPackage(getString(packageName));
        if (start(intent) || start(intent.setPackage(null))) finish();
        else couldNotOpen();
    }

    private boolean start(Intent intent) {
        try {
            startActivity(intent);
            return true;
        } catch (ActivityNotFoundException | SecurityException e) {
            Log.w(TAG, "Could not open " + intent.getPackage(), e);
            return false;
        }
    }

    /** The tool call was not answered, so this conversation cannot go on. The cards still work. */
    private void couldNotOpen() {
        ending = false;
        LiveTalk talk = live;
        live = null;
        if (talk != null) talk.close();
        offline = true;
        caption.setText(R.string.cannot_open);
        status.setText("");
        waitFor(REMOTE_MS);
    }

    // Screen

    private void showMovies() {
        ViewGroup row = findViewById(R.id.movies);
        row.removeAllViews();
        for (Movie movie : movies) {
            View card = getLayoutInflater().inflate(R.layout.item_movie, row, false);
            card.setClipToOutline(true);
            card.setTag(movie);
            ((TextView) card.findViewById(R.id.name)).setText(
                    getString(R.string.movie_card, movie.number(), movie.name()));
            card.setOnClickListener(view -> play(movie));
            card.setOnFocusChangeListener((view, focused) -> view.animate()
                    .scaleX(focused ? FOCUS_SCALE : 1).scaleY(focused ? FOCUS_SCALE : 1).setDuration(FOCUS_MS));
            row.addView(card);
        }
        List<Movie> shown = movies;
        new Thread(() -> loadPictures(row, shown), "movie-pictures").start();
    }

    private void loadPictures(ViewGroup row, List<Movie> shown) {
        MoviePictures.makeAll(this, shown);
        for (Movie movie : shown) {
            Bitmap picture = MoviePictures.get(this, movie);
            if (picture == null) continue;
            handler.post(() -> {
                View card = row.findViewWithTag(movie);
                // A new movie can replace the cards while the pictures load.
                if (card != null) ((ImageView) card.findViewById(R.id.picture)).setImageBitmap(picture);
            });
        }
    }

    private void silenceOtherApps() {
        AudioManager audio = getSystemService(AudioManager.class);
        // Android gives the sound back by itself when this app stops playing and closes.
        audio.requestAudioFocus(new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .build());
    }

    private byte[] recording(@RawRes int id) {
        try (InputStream in = getResources().openRawResource(id)) {
            return readAll(in);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private String asset(String name) {
        try (InputStream in = getAssets().open(name)) {
            return new String(readAll(in), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] readAll(InputStream in) throws IOException {
        byte[] data = new byte[in.available()];
        new DataInputStream(in).readFully(data);
        return data;
    }

    /** Words from the room are only logged after "adb shell setprop log.tag.Cheppandi DEBUG". */
    private static void debug(String text) {
        if (Log.isLoggable(TAG, Log.DEBUG)) Log.d(TAG, text);
    }

    /** Android loses track of the first Back press on a new screen, so onBackPressed is not called for it. */
    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        if (keyCode != KeyEvent.KEYCODE_BACK) return super.onKeyUp(keyCode, event);
        finish();
        return true;
    }

    @Override
    protected void onStop() {
        super.onStop();
        // The mic must never stay open behind another app.
        if (speaker != null) finish();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (mic != null) mic.stop();
        LiveTalk talk = live;
        if (talk != null) talk.close();
        if (speaker != null) speaker.release();
        super.onDestroy();
    }
}
