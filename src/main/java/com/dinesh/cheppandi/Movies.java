package com.dinesh.cheppandi;

import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore.Video.VideoColumns;
import android.provider.MediaStore.Video.Media;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** The movies in the TV storage and on USB drives, newest first. */
final class Movies {

    private static final String TAG = "CheppandiMovies";
    private static final String[] COLUMNS =
            {VideoColumns._ID, VideoColumns.DISPLAY_NAME, VideoColumns.DURATION};

    private Movies() {
    }

    /**
     * Some apps save a movie without telling Android, which then finds it only after a restart.
     * Android skips the files it already knows, so this is quick. It calls back on another thread.
     */
    static void checkForNew(Context context, Runnable done) {
        String[] folders = {Environment.getExternalStorageDirectory().getPath()};
        MediaScannerConnection.scanFile(context, folders, null, (path, uri) -> done.run());
    }

    static List<Movie> find(Context context) {
        long minMs = TimeUnit.MINUTES.toMillis(context.getResources().getInteger(R.integer.movie_min_minutes));
        List<Movie> movies = new ArrayList<>();
        try (Cursor cursor = context.getContentResolver().query(Media.EXTERNAL_CONTENT_URI, COLUMNS,
                VideoColumns.DURATION + " >= ?", new String[]{String.valueOf(minMs)},
                VideoColumns.DATE_ADDED + " DESC")) {
            while (cursor != null && cursor.moveToNext()) {
                long id = cursor.getLong(0);
                Uri uri = ContentUris.withAppendedId(Media.EXTERNAL_CONTENT_URI, id);
                movies.add(new Movie(movies.size() + 1, id, MovieName.from(cursor.getString(1)), uri,
                        cursor.getLong(2)));
            }
        } catch (SecurityException | IllegalArgumentException e) {
            // Android throws the second one while the storage is not ready yet, just after the TV starts.
            Log.w(TAG, "Could not read the movies", e);
        }
        return movies;
    }
}
