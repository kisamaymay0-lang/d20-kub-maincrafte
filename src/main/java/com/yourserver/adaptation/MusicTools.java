package com.yourserver.adaptation;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Внешние программы, без которых не обойтись: {@code yt-dlp} качает трек,
 * {@code ffmpeg} перекодирует его в ogg (другого формата Minecraft не играет).
 *
 * <p>Ставить их руками не нужно: при первом импорте плагин скачивает нужный файл
 * под систему сервера в {@code plugins/f8-plugin/music/bin}. Всё лежит внутри
 * папки плагина, поэтому при переносе сервера ничего не настраивается заново —
 * папка плагина едет вместе с сервером.
 *
 * <p>Если в {@code settings/music.yml} указан свой путь или имя из PATH, берётся
 * он: сначала проверяется конфиг, потом своя копия в папке плагина, и только
 * потом скачивание.
 */
final class MusicTools {

    /** Что именно нужно: у каждой программы свой флаг версии и своё имя файла. */
    enum Tool {
        YTDLP("yt-dlp", "--version"),
        FFMPEG("ffmpeg", "-version");

        final String baseName;
        final String versionFlag;

        Tool(String baseName, String versionFlag) {
            this.baseName = baseName;
            this.versionFlag = versionFlag;
        }
    }

    private static final String YTDLP_RELEASE = "https://github.com/yt-dlp/yt-dlp/releases/latest/download/";
    private static final String FFMPEG_RELEASE =
            "https://github.com/BtbN/FFmpeg-Builds/releases/download/latest/";

    private MusicTools() {
    }

    /** Семейство систем: windows, linux, mac. Нужно и для тестов. */
    static String family(String osName) {
        String os = osName == null ? "" : osName.toLowerCase(Locale.ROOT);
        if (os.contains("win")) return "windows";
        if (os.contains("mac") || os.contains("darwin")) return "mac";
        return "linux";
    }

    static String family() {
        return family(System.getProperty("os.name"));
    }

    static boolean arm(String arch) {
        String value = arch == null ? "" : arch.toLowerCase(Locale.ROOT);
        return value.contains("aarch64") || value.contains("arm64");
    }

    /** Имя файла yt-dlp в релизе под эту систему. */
    static String ytdlpAsset(String family, boolean arm) {
        if ("windows".equals(family)) return arm ? "yt-dlp_arm64.exe" : "yt-dlp.exe";
        if ("mac".equals(family)) return "yt-dlp_macos";
        return arm ? "yt-dlp_linux_aarch64" : "yt-dlp_linux";
    }

    /** Ссылка на архив ffmpeg; {@code null} — готовой сборки для системы нет. */
    static String ffmpegUrl(String family, boolean arm) {
        if ("windows".equals(family)) {
            return FFMPEG_RELEASE + "ffmpeg-master-latest-" + (arm ? "winarm64" : "win64") + "-gpl.zip";
        }
        if ("linux".equals(family)) {
            return FFMPEG_RELEASE + "ffmpeg-master-latest-" + (arm ? "linuxarm64" : "linux64") + "-gpl.tar.xz";
        }
        return null;
    }

    /** Как файл будет называться в папке плагина. */
    static String localName(Tool tool, String family) {
        return "windows".equals(family) ? tool.baseName + ".exe" : tool.baseName;
    }

    /** Запускается ли программа: {@code --version} и код возврата 0. */
    static boolean usable(Tool tool, String command) {
        if (command == null || command.isBlank()) return false;
        try {
            Process process = new ProcessBuilder(command, tool.versionFlag)
                    .redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .start();
            boolean done = process.waitFor(10, TimeUnit.SECONDS);
            if (!done) {
                process.destroyForcibly();
                return false;
            }
            return process.exitValue() == 0;
        } catch (Exception error) {
            return false;
        }
    }

    /** Программа уже есть и запускается: из конфига или своя копия в папке плагина. */
    static boolean ready(MusicPack pack, Tool tool) {
        String configured = tool == Tool.YTDLP ? pack.ytdlp() : pack.ffmpeg();
        if (usable(tool, configured)) return true;
        Path binDir = pack.binDir();
        Path local = binDir == null ? null : binDir.resolve(localName(tool, family()));
        return local != null && usable(tool, local.toString());
    }

    /**
     * Путь к программе, которую точно можно запустить: конфиг → своя копия →
     * скачивание (если включено). Если ничего не вышло — возвращается значение из
     * конфига, чтобы ошибку показал уже запуск.
     */
    static String ensure(MusicPack pack, Tool tool) throws IOException, InterruptedException {
        String configured = tool == Tool.YTDLP ? pack.ytdlp() : pack.ffmpeg();
        if (usable(tool, configured)) return configured;

        String family = family();
        Path binDir = pack.binDir();
        Path local = binDir == null ? null : binDir.resolve(localName(tool, family));
        if (local != null && usable(tool, local.toString())) return local.toString();

        if (local == null || !pack.autoInstall()) return configured;
        install(tool, local, family);
        if (!usable(tool, local.toString())) {
            throw new IOException(tool.baseName + " скачался, но не запускается: " + local);
        }
        return local.toString();
    }

    /** Первая строка версии — для {@code /f8 music check}. */
    static String version(Tool tool, String command) {
        try {
            Process process = new ProcessBuilder(command, tool.versionFlag)
                    .redirectErrorStream(true)
                    .start();
            String output;
            try (InputStream stream = process.getInputStream()) {
                output = new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            }
            if (!process.waitFor(20, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return "не ответил за 20 с";
            }
            return output.lines().filter(line -> !line.isBlank()).findFirst()
                    .orElse("работает").trim();
        } catch (Exception error) {
            return "не запускается: " + error.getMessage();
        }
    }

    /** Строка отчёта для {@code /f8 music check}: версия и откуда взялась. */
    static String report(MusicPack pack, Tool tool, MusicMessages messages) {
        try {
            String command = ensure(pack, tool);
            return messages.text("tool-ok", "tool", tool.baseName,
                    "version", version(tool, command), "path", command);
        } catch (Exception error) {
            return messages.text("tool-fail", "tool", tool.baseName, "error", error.getMessage());
        }
    }

    private static void install(Tool tool, Path target, String family) throws IOException, InterruptedException {
        Files.createDirectories(target.getParent());
        boolean arm = arm(System.getProperty("os.arch"));

        if (tool == Tool.YTDLP) {
            Path temp = target.resolveSibling(target.getFileName() + ".download");
            download(YTDLP_RELEASE + ytdlpAsset(family, arm), temp);
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
        } else {
            String url = ffmpegUrl(family, arm);
            if (url == null) {
                throw new IOException("для этой системы готовой сборки нет — поставьте ffmpeg вручную "
                        + "(brew install ffmpeg) и укажите путь в music.ffmpeg");
            }
            Path archive = target.getParent().resolve("ffmpeg-" + System.nanoTime()
                    + (url.endsWith(".zip") ? ".zip" : ".tar.xz"));
            download(url, archive);
            try {
                if (url.endsWith(".zip")) {
                    unzip(target, archive);
                } else {
                    untar(target, archive);
                }
            } finally {
                Files.deleteIfExists(archive);
            }
        }
        target.toFile().setExecutable(true);
    }

    /** Достать из архива ровно один файл: ffmpeg из подпапки bin (`.exe` на Windows). */
    private static void unzip(Path target, Path archive) throws IOException {
        boolean windows = target.getFileName().toString().endsWith(".exe");
        try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(archive))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                String name = entry.getName().replace('\\', '/');
                if (entry.isDirectory()) continue;
                String fileName = name.substring(name.lastIndexOf('/') + 1);
                if (!fileName.equals(windows ? "ffmpeg.exe" : "ffmpeg")) continue;
                if (!name.contains("/bin/")) continue;
                Files.copy(zip, target, StandardCopyOption.REPLACE_EXISTING);
                return;
            }
        }
        throw new IOException("в архиве ffmpeg не нашёлся bin/ffmpeg");
    }

    /**
     * Linux-сборка ffmpeg лежит в {@code .tar.xz}, а xz в Java нет — распаковываем
     * системным {@code tar} (он есть на любом сервере) и сразу только нужный файл.
     */
    private static void untar(Path target, Path archive) throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(
                "tar", "-xJf", archive.toString(),
                "--strip-components=2", "--wildcards", "*/bin/ffmpeg",
                "-C", target.getParent().toString())
                .redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD);
        Process process = builder.start();
        if (!process.waitFor(180, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new IOException("tar не успел распаковать ffmpeg");
        }
        if (process.exitValue() != 0) {
            throw new IOException("tar не смог распаковать ffmpeg (код " + process.exitValue()
                    + "). Поставьте ffmpeg вручную и укажите путь в music.ffmpeg");
        }
    }

    private static void download(String url, Path target) throws IOException, InterruptedException {
        HttpClient client = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.ALWAYS)
                .connectTimeout(Duration.ofSeconds(20))
                .build();
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofMinutes(10))
                .header("User-Agent", "f8-plugin music")
                .GET()
                .build();
        HttpResponse<Path> response = client.send(request, HttpResponse.BodyHandlers.ofFile(target));
        if (response.statusCode() / 100 != 2) {
            throw new IOException("не скачалось: HTTP " + response.statusCode() + " (" + url + ")");
        }
    }
}
