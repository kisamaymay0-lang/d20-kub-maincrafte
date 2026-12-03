package com.yourserver.adaptation;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;

/**
 * Скачивание и приведение трека к формату Minecraft.
 *
 * <p>Minecraft играет только Ogg Vorbis. Поэтому mp3/m4a/wav прогоняются через
 * ffmpeg, а YouTube-ссылки — через yt-dlp (он сам отдаёт vorbis). Длительность
 * читается из самого файла: разбирается Ogg-контейнер, гранула последней страницы
 * делится на частоту дискретизации из заголовка Vorbis. Внешний ffprobe не нужен.
 *
 * <p>Всё это идёт в отдельном потоке: качать и перекодировать на главном потоке
 * сервера нельзя.
 */
final class MusicImporter {

    /** Готовый трек и его длительность в секундах. */
    record Result(Path file, double seconds) {
    }

    private MusicImporter() {
    }

    /** Качает и перекодирует в фоне. Ошибки приходят в {@link CompletionException}. */
    static CompletableFuture<Result> fetchAsync(MusicPack pack, String url, Path workDir) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return fetch(pack, url, workDir);
            } catch (Exception error) {
                throw new CompletionException(error);
            }
        });
    }

    static Result fetch(MusicPack pack, String url, Path workDir) throws IOException, InterruptedException {
        Files.createDirectories(workDir);
        if (isYoutube(url)) {
            Path out = workDir.resolve("yt-" + System.nanoTime() + ".ogg");
            // Обе программы нужны сразу: yt-dlp качает, ffmpeg перекодирует дорожку
            // в vorbis. Путь к ffmpeg отдаём yt-dlp явно — иначе он искал бы его в PATH.
            String ytdlp = MusicTools.ensure(pack, MusicTools.Tool.YTDLP);
            String ffmpeg = MusicTools.ensure(pack, MusicTools.Tool.FFMPEG);
            runOrFail(List.of(ytdlp, "-x", "--audio-format", "vorbis", "--audio-quality", "4",
                    "--ffmpeg-location", ffmpeg, "--no-playlist", "-o", out.toString(), url),
                    pack.timeoutSeconds(), workDir);
            if (!Files.isRegularFile(out)) {
                throw new IOException("yt-dlp ничего не сохранил (поставьте yt-dlp в PATH сервера "
                        + "или дайте прямую ссылку на файл)");
            }
            return new Result(out, oggSeconds(out));
        }

        Path raw = workDir.resolve("dl-" + System.nanoTime() + ".bin");
        download(url, raw, pack.timeoutSeconds());
        if (isOgg(raw)) {
            return new Result(raw, oggSeconds(raw));
        }

        Path converted = raw.resolveSibling(raw.getFileName() + ".ogg");
        runOrFail(List.of(MusicTools.ensure(pack, MusicTools.Tool.FFMPEG), "-y", "-i", raw.toString(),
                "-c:a", "libvorbis", "-q:a", "4", converted.toString()),
                pack.timeoutSeconds(), workDir);
        if (!Files.isRegularFile(converted)) {
            throw new IOException("ffmpeg не собрал .ogg (он установлен и в PATH?)");
        }
        return new Result(converted, oggSeconds(converted));
    }

    /** 📻 YouTube-ссылки: их нельзя скачать обычным запросом. */
    static boolean isYoutube(String url) {
        String lower = url == null ? "" : url.toLowerCase(Locale.ROOT);
        return lower.contains("youtube.com") || lower.contains("youtu.be");
    }

    private static void download(String url, Path target, int timeoutSeconds) throws IOException, InterruptedException {
        HttpClient client = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.ALWAYS)
                .connectTimeout(Duration.ofSeconds(15))
                .build();
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(timeoutSeconds))
                .header("User-Agent", "f8-plugin music")
                .GET()
                .build();
        HttpResponse<Path> response = client.send(request, HttpResponse.BodyHandlers.ofFile(target));
        if (response.statusCode() / 100 != 2) {
            throw new IOException("ссылка ответила HTTP " + response.statusCode());
        }
    }

    /** Ogg Vorbis начинается с «OggS». */
    static boolean isOgg(Path file) {
        try (var stream = Files.newInputStream(file)) {
            byte[] head = new byte[4];
            if (stream.read(head) != 4) return false;
            return head[0] == 'O' && head[1] == 'g' && head[2] == 'g' && head[3] == 'S';
        } catch (IOException error) {
            return false;
        }
    }

    /** Длительность Ogg Vorbis в секундах; 0 — файл не разобрался. */
    static double oggSeconds(Path file) throws IOException {
        byte[] data = Files.readAllBytes(file);
        int rate = sampleRate(data);
        long granule = lastGranule(data);
        if (rate <= 0 || granule <= 0) return 0;
        return (double) granule / (double) rate;
    }

    /** Частота дискретизации из заголовка Vorbis (первый пакет первой страницы). */
    private static int sampleRate(byte[] data) {
        if (data.length < 30) return 0;
        if (data[0] != 'O' || data[1] != 'g' || data[2] != 'g' || data[3] != 'S') return 0;
        int segments = data[26] & 0xFF;
        int packet = 27 + segments;
        if (packet + 16 > data.length) return 0;
        if (data[packet] != 0x01) return 0;
        if (data[packet + 1] != 'v' || data[packet + 2] != 'o' || data[packet + 3] != 'r'
                || data[packet + 4] != 'b' || data[packet + 5] != 'i' || data[packet + 6] != 's') {
            return 0;
        }
        // версия 4 байта, каналы 1 байт, частота — 4 байта little-endian
        int offset = packet + 12;
        return (data[offset] & 0xFF)
                | (data[offset + 1] & 0xFF) << 8
                | (data[offset + 2] & 0xFF) << 16
                | (data[offset + 3] & 0xFF) << 24;
    }

    /** Номер последнего отсчёта: берём последнюю правдоподобную страницу Ogg. */
    private static long lastGranule(byte[] data) {
        long granule = -1L;
        for (int i = 0; i + 27 <= data.length; i++) {
            if (data[i] != 'O' || data[i + 1] != 'g' || data[i + 2] != 'g' || data[i + 3] != 'S') continue;
            if (data[i + 4] != 0) continue;
            int segments = data[i + 26] & 0xFF;
            if (i + 27 + segments > data.length) continue;
            long value = 0L;
            for (int b = 7; b >= 0; b--) {
                value = (value << 8) | (data[i + 6 + b] & 0xFF);
            }
            if (value > 0) granule = value;
        }
        return granule;
    }

    /** Запустить программу и дождаться её; вывод пишется в файл, чтобы не залипнуть. */
    private static void runOrFail(List<String> command, int timeoutSeconds, Path workDir)
            throws IOException, InterruptedException {
        Path log = Files.createTempFile(workDir, "music-log-", ".txt");
        Process process;
        try {
            process = new ProcessBuilder(command)
                    .redirectErrorStream(true)
                    .redirectOutput(log.toFile())
                    .start();
        } catch (IOException error) {
            throw new IOException("не удалось запустить " + command.get(0)
                    + " — программы нет в PATH сервера", error);
        }
        if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new IOException(command.get(0) + " не успел за " + timeoutSeconds + " с");
        }
        int code = process.exitValue();
        if (code != 0) {
            throw new IOException(command.get(0) + " завершился с кодом " + code + ": " + tail(log));
        }
    }

    private static String tail(Path log) {
        try {
            String text = Files.readString(log, StandardCharsets.UTF_8).trim();
            return text.length() > 400 ? text.substring(text.length() - 400) : text;
        } catch (IOException error) {
            return "вывод недоступен";
        }
    }
}
