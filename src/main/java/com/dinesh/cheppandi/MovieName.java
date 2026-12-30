package com.dinesh.cheppandi;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Turns a file name such as "River.Song.2026.1080p.x265.mkv" into the name that people say. */
final class MovieName {

    private static final Pattern EXTENSION = Pattern.compile("\\.[A-Za-z0-9]{2,4}$");
    /** "[Group] - ", "@Channel - " and "www.site.com - " in front of the name. */
    private static final Pattern UPLOADER =
            Pattern.compile("^\\s*(\\[[^]]*]|@\\S+|www\\.\\S+)[\\s_-]*", Pattern.CASE_INSENSITIVE);
    /** The year, or the first technical word when there is no year. The name ends there. */
    private static final Pattern NAME_END = Pattern.compile(
            "[\\s._(\\[-]+((19|20)\\d{2}|\\d{3,4}p|4k|web|web-?dl|web-?rip|hd-?rip|blu-?ray|br-?rip|dvd-?rip|hdtv|x26[45]|hevc)"
                    + "(?=$|[\\s._)\\]-])",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern SINGLE_LETTERS = Pattern.compile("\\p{L}( \\p{L})+");

    private MovieName() {
    }

    static String from(String fileName) {
        String name = EXTENSION.matcher(fileName).replaceFirst("");
        name = UPLOADER.matcher(name).replaceFirst("");
        Matcher end = NAME_END.matcher(name);
        if (end.find() && end.start() > 0) name = name.substring(0, end.start());
        name = name.replaceAll("[._\\s]+", " ").trim();
        if (SINGLE_LETTERS.matcher(name).matches()) name = name.replace(' ', '.');
        return name.isEmpty() ? fileName : name;
    }
}
