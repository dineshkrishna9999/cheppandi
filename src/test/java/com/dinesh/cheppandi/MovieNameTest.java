package com.dinesh.cheppandi;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class MovieNameTest {

    @Test
    public void namesWithAYear() {
        check("The Long Road Home", "The Long Road Home (2025) Telugu WEBDL 1080p AVC (DD+5.1 .mkv");
        check("River Song", "River.Song.2026.1080p.10Bit.WEB-DL..DS4K.mkv");
        check("A.B.C.D", "A_B_C_D_2026_1080p_10bit_WEBRip_x265_HEVC_ESub.mkv");
        check("1 Moon", "1 Moon (2014) 1080p.mkv");
        check("2018", "2018 (2023) Telugu 1080p.mkv");
    }

    @Test
    public void namesWithAnUploaderInFront() {
        check("River Song", "@SomeChannel - River Song (2026) Telugu 720p.mkv");
        check("River Song", "[Some Group] - River Song (2026) Telugu 720p.mkv");
        check("River Song", "www.example.com - River Song (2026).mkv");
    }

    @Test
    public void namesWithoutAYear() {
        check("Harvest", "Harvest.720p.HDRip.mp4");
        check("Harvest", "Harvest.mp4");
    }

    private static void check(String name, String fileName) {
        assertEquals(name, MovieName.from(fileName));
    }
}
