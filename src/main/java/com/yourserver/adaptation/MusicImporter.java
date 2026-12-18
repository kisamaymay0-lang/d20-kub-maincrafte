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
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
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

        if (!isLink(url)) {
            // Не ссылка — значит файл, который владелец положил в music/incoming.
            Path source = localFile(pack, url);
            if (source == null) {
                throw new IOException("файл «" + url + "» не найден в " + pack.incomingDir());
            }
            return toOgg(pack, source, workDir);
        }

        // Яндекс.Диск отдаёт файл только через свой API: по ссылке на страницу
        // приходит HTML, поэтому сначала спрашиваем прямой адрес.
        if (isYandex(url)) {
            String href = yandexHref(url);
            if (href == null) {
                throw new IOException("Яндекс.Диск не отдал файл — проверьте, что у ссылки доступ «по ссылке»");
            }
            url = href;
        }
        url = directLink(url);

        if (isYoutube(url)) {
            String ytdlp = MusicTools.ensure(pack, MusicTools.Tool.YTDLP);
            String ffmpeg = MusicTools.ensure(pack, MusicTools.Tool.FFMPEG);
            String prefix = "yt-" + System.nanoTime();
            // Имя без жёсткого расширения: что именно сохранит yt-dlp — vorbis, opus
            // или вообще исходный поток — решает он сам. Поэтому потом просто ищем
            // любой файл с нашим префиксом и при необходимости перекодируем сами.
            Path template = workDir.resolve(prefix + ".%(ext)s");
            Path log = runOrFail(List.of(ytdlp, "-x", "--audio-format", "vorbis", "--audio-quality", "4",
                    "--ffmpeg-location", ffmpeg, "--no-playlist", "-o", template.toString(), url),
                    pack.timeoutSeconds(), workDir);
            Path produced = produced(workDir, prefix);
            if (produced == null) {
                throw new IOException("yt-dlp ничего не сохранил: " + tail(log));
            }
            return toOgg(pack, produced, workDir);
        }

        Path raw = workDir.resolve("dl-" + System.nanoTime() + ".bin");
        download(url, raw, pack.timeoutSeconds());
        return toOgg(pack, raw, workDir);
    }

    /**
     * Ссылка → прямая ссылка на файл. Google Диск и Dropbox по «обычной» ссылке
     * отдают страницу, а не файл, поэтому их адреса переводим в скачиваемые.
     */
    static String directLink(String url) {
        if (url == null) return null;
        String trimmed = url.trim();
        String lower = trimmed.toLowerCase(Locale.ROOT);

        if (lower.contains("drive.google.com") || lower.contains("docs.google.com")) {
            String id = driveId(trimmed);
            return id == null ? trimmed
                    : "https://drive.usercontent.google.com/download?id=" + id
                    + "&export=download&confirm=t";
        }

        if (lower.contains("dropbox.com")) {
            if (lower.contains("dl=0")) return trimmed.replace("dl=0", "dl=1");
            return lower.contains("?") ? trimmed + "&dl=1" : trimmed + "?dl=1";
        }

        return trimmed;
    }

    /** Номер файла из ссылки Google Диска: /file/d/<id>/… или ?id=<id>. */
    private static String driveId(String url) {
        int file = url.indexOf("/file/d/");
        if (file >= 0) {
            int start = file + "/file/d/".length();
            int end = url.indexOf('/', start);
            return end > start ? url.substring(start, end) : url.substring(start);
        }
        int idParam = url.indexOf("id=");
        if (idParam >= 0) {
            int start = idParam + 3;
            int end = url.indexOf('&', start);
            return end > start ? url.substring(start, end) : url.substring(start);
        }
        return null;
    }

    /** Яндекс.Диск: и старый yadi.sk, и новый disk.yandex.*. */
    static boolean isYandex(String url) {
        String lower = url == null ? "" : url.toLowerCase(Locale.ROOT);
        return lower.contains("disk.yandex") || lower.contains("yadi.sk");
    }

    /** Публичная ссылка Яндекс.Диска → прямой адрес файла (API отдаёт JSON с href). */
    private static String yandexHref(String url) throws IOException, InterruptedException {
        String api = "https://cloud-api.yandex.net/v1/disk/public/resources/download?public_key="
                + java.net.URLEncoder.encode(url.trim(), StandardCharsets.UTF_8);
        HttpClient client = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.ALWAYS)
                .connectTimeout(Duration.ofSeconds(15))
                .build();
        HttpRequest request = HttpRequest.newBuilder(URI.create(api))
                .timeout(Duration.ofSeconds(30))
                .header("User-Agent", "f8-plugin music")
                .GET()
                .build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() / 100 != 2) return null;
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("\"href\"\\s*:\\s*\"([^\"]+)\"")
                .matcher(response.body());
        return matcher.find() ? matcher.group(1).replace("\\/", "/") : null;
    }

    /** Ссылка это (http/https) или имя локального файла. */
    static boolean isLink(String value) {
        if (value == null) return false;
        String lower = value.trim().toLowerCase(Locale.ROOT);
        return lower.startsWith("http://") || lower.startsWith("https://");
    }

    /** Локальный файл: из music/incoming или абсолютный путь. {@code null} — нет такого. */
    static Path localFile(MusicPack pack, String value) {
        if (value == null || value.isBlank()) return null;
        try {
            Path direct = Path.of(value.trim());
            if (direct.isAbsolute() && Files.isRegularFile(direct)) return direct;
            Path folder = pack.incomingDir();
            if (folder == null) return null;
            Path inside = folder.resolve(value.trim()).normalize();
            return Files.isRegularFile(inside) ? inside : null;
        } catch (RuntimeException error) {
            return null;
        }
    }

    /** Что лежит в music/incoming — для подсказок по Tab. */
    static List<String> incomingNames(MusicPack pack) {
        List<String> names = new ArrayList<>();
        Path dir = pack.incomingDir();
        if (dir == null || !Files.isDirectory(dir)) return names;
        try (Stream<Path> files = Files.list(dir)) {
            files.filter(Files::isRegularFile)
                    .map(path -> path.getFileName().toString())
                    .sorted()
                    .forEach(names::add);
        } catch (IOException error) {
            return names;
        }
        return names;
    }

    /** Любой аудиофайл → ogg: готовый ogg отдаём как есть, остальное перекодируем. */
    private static Result toOgg(MusicPack pack, Path source, Path workDir)
            throws IOException, InterruptedException {
        if (isOgg(source)) {
            return new Result(source, oggSeconds(source));
        }
        Path converted = workDir.resolve("ogg-" + System.nanoTime() + ".ogg");
        Path log = runOrFail(List.of(MusicTools.ensure(pack, MusicTools.Tool.FFMPEG), "-y", "-i",
                source.toString(), "-c:a", "libvorbis", "-q:a", "4", converted.toString()),
                pack.timeoutSeconds(), workDir);
        if (!Files.isRegularFile(converted)) {
            throw new IOException("ffmpeg не собрал ogg: " + tail(log));
        }
        return new Result(converted, oggSeconds(converted));
    }

    /** Самый свежий файл с нашим префиксом — то, что реально сохранил yt-dlp. */
    private static Path produced(Path workDir, String prefix) throws IOException {
        try (Stream<Path> files = Files.list(workDir)) {
            return files.filter(Files::isRegularFile)
                    .filter(path -> !path.getFileName().toString().endsWith(".txt"))
                    .filter(path -> path.getFileName().toString().startsWith(prefix))
                    .max(java.util.Comparator.comparingLong(path -> path.toFile().lastModified()))
                    .orElse(null);
        }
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
        if (looksLikePage(target)) {
            Files.deleteIfExists(target);
            throw new IOException("по ссылке пришла страница, а не файл — нужна ссылка «скачать» "
                    + "(Google Диск и Яндекс.Диск подходят, если у файла доступ «по ссылке»)");
        }
    }

    /** Вместо аудио скачалась страница: HTML или JSON. */
    private static boolean looksLikePage(Path file) {
        try (java.io.InputStream stream = Files.newInputStream(file)) {
            byte[] head = stream.readNBytes(256);
            String text = new String(head, StandardCharsets.UTF_8).trim().toLowerCase(Locale.ROOT);
            return text.startsWith("<!doctype") || text.startsWith("<html") || text.startsWith("{");
        } catch (IOException error) {
            return false;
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
    private static Path runOrFail(List<String> command, int timeoutSeconds, Path workDir)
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
        return log;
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
