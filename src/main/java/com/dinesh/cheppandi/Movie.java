package com.dinesh.cheppandi;

import android.net.Uri;

/** One movie file. The number is its place on the screen, which is also what people say: "the second one". */
record Movie(int number, long mediaId, String name, Uri uri, long durationMs) {
}
