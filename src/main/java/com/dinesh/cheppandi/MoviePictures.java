package com.dinesh.cheppandi;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;
import android.util.Log;

import androidx.annotation.Nullable;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** One still picture from each movie, made once and kept in the cache. */
final class MoviePictures {

    private static final String TAG = "CheppandiPictures";
    private static final int WIDTH = 480;
    private static final int HEIGHT = 270;
    private static final int QUALITY = 85;
    /** Openings are often black or show only logos. */
    private static final double PLACE_IN_MOVIE = 0.2;

    private MoviePictures() {
    }

    static synchronized void makeAll(Context context, List<Movie> movies) {
        for (Movie movie : movies) {
            File file = file(context, movie);
            if (!file.exists()) make(context, movie, file);
        }
    }

    @Nullable
    static Bitmap get(Context context, Movie movie) {
        return BitmapFactory.decodeFile(file(context, movie).getPath());
    }

    private static File file(Context context, Movie movie) {
        return new File(context.getCacheDir(), "movie-" + movie.mediaId() + "-" + movie.durationMs() + ".jpg");
    }

    private static void make(Context context, Movie movie, File file) {
        MediaMetadataRetriever video = new MediaMetadataRetriever();
        try {
            video.setDataSource(context, movie.uri());
            long timeUs = TimeUnit.MILLISECONDS.toMicros((long) (movie.durationMs() * PLACE_IN_MOVIE));
            Bitmap picture = video.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    WIDTH, HEIGHT);
            if (picture == null) return;
            try (FileOutputStream out = new FileOutputStream(file)) {
                picture.compress(Bitmap.CompressFormat.JPEG, QUALITY, out);
            }
        } catch (IOException | RuntimeException e) {
            // Some files cannot be decoded this way. Their card shows the name only.
            Log.w(TAG, "No picture for " + movie.name(), e);
        } finally {
            try {
                video.release();
            } catch (IOException e) {
                Log.w(TAG, "Could not close the movie", e);
            }
        }
    }
}
