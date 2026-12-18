package com.yourserver.adaptation;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Ogg Opus для Plasmo Voice.
 *
 * <p>Голосовой чат передаёт не файл, а готовые кадры Opus по 20 мс. Поэтому трек
 * один раз перекодируется в Ogg Opus через ffmpeg, а оттуда вынимаются сами
 * пакеты — клиенту не нужен ни звук в ресурспаке, ни сам файл: он просто получает
 * кадры, как обычный голос.
 */
final class MusicOpus {

    private MusicOpus() {
    }

    /** Перекодировать что угодно в Ogg Opus по 20 мс. Возвращает файл или {@code null}. */
    static Path ensure(MusicPack pack, Path source, Path target, Path workDir) {
        return ensure(pack, source, target, workDir, 0);
    }

    static Path ensure(MusicPack pack, Path source, Path target, Path workDir, int level) {
        if (target == null) return null;
        try {
            if (Files.isRegularFile(target)
                    && Files.getLastModifiedTime(target).compareTo(Files.getLastModifiedTime(source)) >= 0) {
                return target;
            }
            Files.createDirectories(target.getParent());
            Files.createDirectories(workDir);
            String ffmpeg = MusicTools.ensure(pack, MusicTools.Tool.FFMPEG);
            Path log = workDir.resolve("opus-" + System.nanoTime() + ".log");
            Process process = new ProcessBuilder(ffmpeg, "-y", "-i", source.toString(),
                    "-vn", "-af", CopperAudio.filter(level), "-c:a", "libopus", "-b:a", "64k", "-ar", "48000", "-ac", "2",
                    "-frame_duration", "20", "-application", "audio",
                    "-f", "ogg", target.toString())
                    .redirectErrorStream(true)
                    .redirectOutput(log.toFile())
                    .start();
            if (!process.waitFor(pack.timeoutSeconds(), TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return null;
            }
            Files.deleteIfExists(log);
            if (process.exitValue() != 0 || !Files.isRegularFile(target)) return null;
            return target;
        } catch (IOException | InterruptedException error) {
            return null;
        }
    }

    /**
     * Кадры из Ogg Opus: страницы склеиваются в пакеты по таблице сегментов
     * (сегмент 255 — продолжение пакета), служебные OpusHead/OpusTags пропускаются.
     */
    static List<byte[]> frames(Path file) throws IOException {
        byte[] data = Files.readAllBytes(file);
        List<byte[]> packets = new ArrayList<>();
        java.io.ByteArrayOutputStream current = new java.io.ByteArrayOutputStream();
        boolean pending = false;
        int index = 0;

        while (index + 27 <= data.length) {
            if (data[index] != 'O' || data[index + 1] != 'g' || data[index + 2] != 'g' || data[index + 3] != 'S') {
                index++;
                continue;
            }
            int segments = data[index + 26] & 0xFF;
            int table = index + 27;
            int payload = table + segments;
            if (payload > data.length) break;

            int cursor = payload;
            boolean broken = false;
            for (int segment = 0; segment < segments; segment++) {
                int length = data[table + segment] & 0xFF;
                if (cursor + length > data.length) {
                    broken = true;
                    break;
                }
                current.write(data, cursor, length);
                cursor += length;
                pending = length == 255;
                if (!pending) {
                    byte[] packet = current.toByteArray();
                    current.reset();
                    if (!isHeader(packet)) packets.add(packet);
                }
            }
            if (broken) break;
            index = cursor;
        }
        return packets;
    }

    /** OpusHead и OpusTags — не звук, их в поток кадров отдавать нельзя. */
    private static boolean isHeader(byte[] packet) {
        if (packet.length < 8) return false;
        String head = new String(packet, 0, 8, StandardCharsets.US_ASCII);
        return head.startsWith("OpusHead") || head.startsWith("OpusTags");
    }
}
