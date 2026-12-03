package com.yourserver.adaptation;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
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
    void кадрыИзOggOpus() throws Exception {
        byte[] head = "OpusHead".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        byte[] tags = "OpusTags".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        byte[] first = filled(100, (byte) 1);
        // 265 байт = 255 + 10: пакет продолжается на следующем сегменте.
        byte[] second = filled(265, (byte) 2);

        java.io.ByteArrayOutputStream ogg = new java.io.ByteArrayOutputStream();
        writePage(ogg, new byte[][]{head});
        writePage(ogg, new byte[][]{tags});
        writePage(ogg, new byte[][]{first});
        writePage(ogg, new byte[][]{
                java.util.Arrays.copyOfRange(second, 0, 255),
                java.util.Arrays.copyOfRange(second, 255, 265)});

        java.nio.file.Path file = java.nio.file.Files.createTempFile("f8-opus", ".opus");
        java.nio.file.Files.write(file, ogg.toByteArray());
        java.util.List<byte[]> frames = MusicOpus.frames(file);
        java.nio.file.Files.deleteIfExists(file);

        // Служебные OpusHead/OpusTags в поток кадров не попадают.
        assertEquals(2, frames.size());
        assertArrayEquals(first, frames.get(0));
        assertArrayEquals(second, frames.get(1));
    }

    private static byte[] filled(int size, byte value) {
        byte[] data = new byte[size];
        java.util.Arrays.fill(data, value);
        return data;
    }

    /** Страница Ogg: сегмент 255 означает продолжение пакета. */
    private static void writePage(java.io.ByteArrayOutputStream out, byte[][] packets) {
        java.io.ByteArrayOutputStream payload = new java.io.ByteArrayOutputStream();
        java.io.ByteArrayOutputStream table = new java.io.ByteArrayOutputStream();
        for (byte[] packet : packets) {
            int offset = 0;
            int left = packet.length;
            while (left >= 255) {
                table.write(255);
                payload.write(packet, offset, 255);
                offset += 255;
                left -= 255;
            }
            table.write(left);
            payload.write(packet, offset, left);
        }
        out.write('O');
        out.write('g');
        out.write('g');
        out.write('S');
        out.write(0);
        out.write(0);
        for (int i = 0; i < 8; i++) out.write(0);
        for (int i = 0; i < 12; i++) out.write(0);
        out.write(table.size());
        out.writeBytes(table.toByteArray());
        out.writeBytes(payload.toByteArray());
    }

    @Test
    void прямыеСсылкиИзОблаков() {
        // Google Диск и Dropbox по обычной ссылке отдают страницу — переводим в скачиваемую.
        assertEquals("https://drive.usercontent.google.com/download?id=ABC123&export=download&confirm=t",
                MusicImporter.directLink("https://drive.google.com/file/d/ABC123/view?usp=sharing"));
        assertEquals("https://drive.usercontent.google.com/download?id=XYZ&export=download&confirm=t",
                MusicImporter.directLink("https://drive.google.com/open?id=XYZ"));
        assertEquals("https://www.dropbox.com/s/abc/track.mp3?dl=1",
                MusicImporter.directLink("https://www.dropbox.com/s/abc/track.mp3?dl=0"));
        assertEquals("https://example.com/a.mp3",
                MusicImporter.directLink("https://example.com/a.mp3"));

        assertTrue(MusicImporter.isYandex("https://disk.yandex.ru/d/abc"));
        assertTrue(MusicImporter.isYandex("https://yadi.sk/d/abc"));
        assertFalse(MusicImporter.isYandex("https://example.com/a.mp3"));
    }

    @Test
    void ссылкаИлииФайлИзПапки() {
        assertTrue(MusicImporter.isLink("https://youtu.be/abc"));
        assertTrue(MusicImporter.isLink("  HTTP://example.com/a.mp3 "));
        assertFalse(MusicImporter.isLink("track.mp3"));
        assertFalse(MusicImporter.isLink("C:/music/track.mp3"));
        assertFalse(MusicImporter.isLink(null));
    }

    @Test
    void именаИСсылкиПрограммПоСистеме() {
        // yt-dlp: в релизе на каждую систему свой файл.
        assertEquals("yt-dlp.exe", MusicTools.ytdlpAsset("windows", false));
        assertEquals("yt-dlp_arm64.exe", MusicTools.ytdlpAsset("windows", true));
        assertEquals("yt-dlp_linux", MusicTools.ytdlpAsset("linux", false));
        assertEquals("yt-dlp_linux_aarch64", MusicTools.ytdlpAsset("linux", true));
        assertEquals("yt-dlp_macos", MusicTools.ytdlpAsset("mac", false));

        // ffmpeg: у BtbN для Windows архив, для Linux tar.xz, для mac готового нет.
        assertTrue(MusicTools.ffmpegUrl("windows", false).endsWith("ffmpeg-master-latest-win64-gpl.zip"));
        assertTrue(MusicTools.ffmpegUrl("linux", true).endsWith("ffmpeg-master-latest-linuxarm64-gpl.tar.xz"));
        assertNull(MusicTools.ffmpegUrl("mac", false));

        assertEquals("windows", MusicTools.family("Windows 11"));
        assertEquals("linux", MusicTools.family("Linux"));
        assertEquals("mac", MusicTools.family("Mac OS X"));
        assertEquals("ffmpeg.exe", MusicTools.localName(MusicTools.Tool.FFMPEG, "windows"));
        assertEquals("yt-dlp", MusicTools.localName(MusicTools.Tool.YTDLP, "linux"));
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
