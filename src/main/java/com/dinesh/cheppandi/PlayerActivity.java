package com.dinesh.cheppandi;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.KeyEvent;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.TrackSelectionParameters;
import androidx.media3.common.Tracks;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.ui.PlayerView;

import java.util.HashSet;
import java.util.Set;

/**
 * Plays one movie and continues where it was left. Some TVs get stuck on a Dolby track, so a movie that
 * does not move is tried again with its next sound track.
 */
@OptIn(markerClass = UnstableApi.class)
public final class PlayerActivity extends Activity implements Player.Listener {

    private static final String TAG = "CheppandiPlayer";
    private static final String PREFS = "movie_positions";
    /** Sound tracks that got stuck before, so that the wait happens only once for each movie. */
    private static final String STUCK_SOUND = "stuck_sound:";
    private static final long CHECK_MS = 1_000;
    /** Media3 itself gives up after 10 seconds, so this has to be shorter. */
    private static final int STUCK_CHECKS = 4;
    /** The end titles. A movie left here starts from the beginning next time. */
    private static final double FINISHED = 0.95;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable check = this::check;
    private final Set<String> triedSound = new HashSet<>();
    private SharedPreferences positions;
    private PlayerView view;
    private ExoPlayer player;
    private TrackSelectionParameters selection;
    private long resumePosition;
    private long lastPosition = C.TIME_UNSET;
    private int stuckChecks;
    private boolean playOnReturn = true;

    static Intent intent(Context context, Movie movie) {
        return new Intent(context, PlayerActivity.class).setData(movie.uri());
    }

    @Override
    protected void onCreate(@Nullable Bundle state) {
        super.onCreate(state);
        positions = getSharedPreferences(PREFS, MODE_PRIVATE);
        view = new PlayerView(this);
        view.setKeepScreenOn(true);
        view.setShowSubtitleButton(true);
        view.setShowNextButton(false);
        view.setShowPreviousButton(false);
        view.setControllerAutoShow(false);
        view.setKeepContentOnPlayerReset(true);
        setContentView(view);
        load();
    }

    /** Another movie was chosen while this one was open. */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        playOnReturn = true;
        load();
    }

    private void load() {
        triedSound.clear();
        triedSound.addAll(positions.getStringSet(STUCK_SOUND + movie(), Set.of()));
        selection = null;
        resumePosition = positions.getLong(movie().toString(), 0);
    }

    private Uri movie() {
        return getIntent().getData();
    }

    @Override
    protected void onResume() {
        super.onResume();
        player = new ExoPlayer.Builder(this).build();
        player.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true);
        if (selection == null) {
            selection = player.getTrackSelectionParameters().buildUpon()
                    .setPreferredAudioLanguage(getString(R.string.live_language))
                    // Subtitles stay off until someone turns them on with the button.
                    .setIgnoredTextSelectionFlags(C.SELECTION_FLAG_DEFAULT | C.SELECTION_FLAG_FORCED)
                    .build();
        }
        player.setTrackSelectionParameters(selection);
        player.setMediaItem(MediaItem.fromUri(movie()), resumePosition);
        player.setPlayWhenReady(playOnReturn);
        player.addListener(this);
        view.setPlayer(player);
        if (playOnReturn) player.prepare();
        else view.showController();
        stuckChecks = 0;
        lastPosition = C.TIME_UNSET;
        handler.postDelayed(check, CHECK_MS);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacksAndMessages(null);
        playOnReturn = player.getPlayWhenReady();
        selection = player.getTrackSelectionParameters();
        resumePosition = player.getCurrentPosition();
        savePosition();
        view.setPlayer(null);
        player.removeListener(this);
        player.release();
        player = null;
        super.onPause();
    }

    @Override
    public void onPlayWhenReadyChanged(boolean ready, int reason) {
        // Pausing alone keeps the TV's direct Dolby output open and blocks HDMI.
        if (!ready && player.getPlayerError() == null && player.getPlaybackState() != Player.STATE_ENDED) {
            savePosition();
            player.stop();
        }
    }

    private void savePosition() {
        long position = player.getCurrentPosition();
        long length = player.getDuration();
        boolean finished = length != C.TIME_UNSET && position > length * FINISHED;
        positions.edit().putLong(movie().toString(), finished ? 0 : position).apply();
    }

    private void check() {
        long position = player.getCurrentPosition();
        stuckChecks = player.isPlaying() && position == lastPosition ? stuckChecks + 1 : 0;
        lastPosition = position;
        if (stuckChecks >= STUCK_CHECKS) {
            stuckChecks = 0;
            tryNextSound("the movie is stuck");
            positions.edit().putStringSet(STUCK_SOUND + movie(), new HashSet<>(triedSound)).apply();
        }
        if (Log.isLoggable(TAG, Log.DEBUG)) Log.d(TAG, "at " + position + " playing " + player.isPlaying());
        handler.postDelayed(check, CHECK_MS);
    }

    @Override
    public void onPlayerError(@NonNull PlaybackException error) {
        tryNextSound(error.getErrorCodeName());
    }

    @Override
    public void onTracksChanged(@NonNull Tracks tracks) {
        for (Tracks.Group group : tracks.getGroups()) {
            if (group.isSelected() && triedSound.contains(group.getMediaTrackGroup().id)) {
                // Not from inside this callback: the player is still telling its other listeners.
                handler.post(() -> tryNextSound("it was stuck before"));
                return;
            }
        }
    }

    @Override
    public void onPlaybackStateChanged(int state) {
        if (state == Player.STATE_ENDED) finish();
    }

    private void tryNextSound(String reason) {
        Tracks.Group next = null;
        for (Tracks.Group group : player.getCurrentTracks().getGroups()) {
            if (group.getType() != C.TRACK_TYPE_AUDIO) continue;
            String id = group.getMediaTrackGroup().id;
            if (group.isSelected()) triedSound.add(id);
            else if (next == null && !triedSound.contains(id) && group.isSupported()) next = group;
        }
        if (next == null) {
            Log.w(TAG, "Cannot play this movie: " + reason);
            triedSound.clear();
            positions.edit().remove(STUCK_SOUND + movie()).apply();
            openOtherPlayer();
            return;
        }
        Log.w(TAG, "Next sound track, " + next.getTrackFormat(0).sampleMimeType + ": " + reason);
        long position = player.getCurrentPosition();
        // A full stop is needed: the TV's sound output does not recover by itself.
        player.stop();
        player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon()
                .setOverrideForType(new TrackSelectionOverride(next.getMediaTrackGroup(), 0)).build());
        player.seekTo(position);
        player.prepare();
    }

    private void openOtherPlayer() {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(movie(), "video/*")
                    .setPackage(getString(R.string.other_player_package))
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (ActivityNotFoundException | SecurityException e) {
            Log.w(TAG, "No other player", e);
        }
        finish();
    }

    /** The first key press shows the controls, whichever view has the focus. */
    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getKeyCode() == KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(event);
        return view.dispatchKeyEvent(event) || super.dispatchKeyEvent(event);
    }
}
