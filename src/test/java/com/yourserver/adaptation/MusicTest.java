package com.yourserver.adaptation;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Своя музыка: разбор команды, номера треков, длительность и ключи пака.
 * Bukkit-сервер здесь не нужен — проверяется чистая логика.
 */
class MusicTest {

    @Test
    void кавычкиСклеиваютНазвание() {
        assertEquals(List.of("Мой трек", "https://example.com/a.mp3"),
                F8Command.splitArguments("\"Мой трек\" \"https://example.com/a.mp3\""));
        assertEquals(List.of("Название", "https://example.com/a.mp3"),
                F8Command.splitArguments("Название https://example.com/a.mp3"));
        assertEquals(List.of("list"), F8Command.splitArguments("list"));
        assertEquals(List.of(), F8Command.splitArguments("   "));
    }

    @Test
    void номерТрекаИзНазвания() {
        assertEquals("moy-trek", MusicSongs.slug("Мой трек"));
        assertEquals("lava-chicken", MusicSongs.slug("Lava Chicken"));
        assertEquals("track", MusicSongs.slug("!!!"));
        assertTrue(MusicSongs.slug("Очень длинное название трека для проверки обрезки").length() <= 32);
        assertEquals("schuka", MusicSongs.slug("Щука"));
        assertEquals("yolka", MusicSongs.slug("Ёлка"));
    }

    @Test
    void вНастройкахЕстьКлючиДляCraftEngine() throws Exception {
        String text;
        try (java.io.InputStream stream = getClass().getResourceAsStream("/settings/music.yml")) {
            assertNotNull(stream, "settings/music.yml должен попадать в jar");
            text = new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
        // Пак раздаёт CraftEngine: без этого ключа музыка не доедет до игроков.
        assertTrue(text.contains("craftengine-reload: true"));
        assertTrue(text.contains("pack-url:"));
        assertTrue(text.contains("pack-folder:"));
    }

    @Test
    void ключЗвукаСовпадаетСПаком() {
        assertEquals("f8music:music.lava", CustomDisc.eventKey("lava"));
        assertEquals("#lava", CustomDisc.token("lava"));
    }

    @Test
    void длительностьВТиках() {
        assertEquals(20L, CustomDisc.ticks(1.0D));
        assertEquals(21L, CustomDisc.ticks(1.01D), "дробная длительность округляется вверх");
        assertEquals(0L, CustomDisc.ticks(0));
        assertEquals(0L, CustomDisc.ticks(Double.NaN));
    }

    @Test
    void youtubeОтдельныйПуть() {
        assertTrue(MusicImporter.isYoutube("https://www.youtube.com/watch?v=abc"));
        assertTrue(MusicImporter.isYoutube("https://youtu.be/abc"));
        assertFalse(MusicImporter.isYoutube("https://example.com/song.ogg"));
    }
}
