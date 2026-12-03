package com.yourserver.adaptation;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Музыка в ресурспаке.
 *
 * <p>Своя музыка слышна только тогда, когда звук есть у клиента. Поэтому трек
 * кладётся в пак сервера отдельным namespace {@code f8music} — он не пересекается
 * с {@code f8resurs}, значит ничего из уже сделанного пака не перезаписать:
 * <ul>
 *   <li>{@code assets/f8music/sounds/music/<номер>.ogg} — сам звук;</li>
 *   <li>{@code assets/f8music/sounds.json} — событие {@code music.<номер>},
 *       то есть ключ {@code f8music:music.<номер>}, который и просит плагин.</li>
 * </ul>
 *
 * <p>После этого пак пересобирается в архив ({@code pack-zip}), а игрокам он
 * выдаётся по адресу {@code pack-url} — так музыка доезжает до всех, а не только
 * до того, кто её записал.
 */
final class MusicPack {

    private static final String NAMESPACE = "f8music";

    private final JavaPlugin plugin;

    private Path folder;
    private Path zip;
    private String url = "";
    private double volume = 4.0D;
    private double range = 65.0D;
    private String ffmpeg = "ffmpeg";
    private String ytdlp = "yt-dlp";
    private int maxSeconds = 900;
    private int timeoutSeconds = 120;
    /** После импорта просить CraftEngine пересобрать пак (он его и раздаёт). */
    private boolean craftengineReload = true;
    /** Скачивать yt-dlp и ffmpeg в папку плагина, если их нет на сервере. */
    private boolean autoInstall = true;
    /** Сколько своих треков сервер держит всего: пак растёт вместе с каталогом. */
    private int maxTracks = 50;
    /** Куда играть свою музыку: auto — через Plasmo Voice, если он есть. */
    private String backend = "auto";

    /** Тексты отчёта из settings/music.yml → messages. */
    private final MusicMessages messages;

    MusicPack(JavaPlugin plugin) {
        this.plugin = plugin;
        this.messages = new MusicMessages(plugin);
        reload();
    }

    /** Перечитать settings/music.yml (после /f8 reload тоже). */
    void reload() {
        messages.reload();
        File file = Layout.settings(plugin, "music.yml").toFile();
        YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        String folderName = config.getString("music.pack-folder", "resourcepack");
        String zipName = config.getString("music.pack-zip", "f8resurs-resourcepack.zip");
        url = config.getString("music.pack-url", "");
        volume = config.getDouble("music.volume", 4.0D);
        range = config.getDouble("music.range", 65.0D);
        ffmpeg = config.getString("music.ffmpeg", "ffmpeg");
        ytdlp = config.getString("music.ytdlp", "yt-dlp");
        maxSeconds = Math.max(10, config.getInt("music.max-seconds", 900));
        timeoutSeconds = Math.max(10, config.getInt("music.timeout-seconds", 120));
        craftengineReload = config.getBoolean("music.craftengine-reload", true);
        autoInstall = config.getBoolean("music.auto-install", true);
        maxTracks = Math.max(1, config.getInt("music.max-tracks", 50));
        backend = config.getString("music.backend", "auto");

        Path root = serverRoot();
        folder = folderName == null || folderName.isBlank() ? null : root.resolve(folderName).normalize();
        zip = zipName == null || zipName.isBlank() ? null : root.resolve(zipName).normalize();
    }

    private Path serverRoot() {
        File data = plugin.getDataFolder();
        File parent = data == null ? null : data.getParentFile();
        File root = parent == null ? null : parent.getParentFile();
        return (root == null ? new File(".") : root).toPath().toAbsolutePath().normalize();
    }

    String url() {
        return url == null ? "" : url.trim();
    }

    double volume() {
        return volume;
    }

    double range() {
        return range;
    }

    String ffmpeg() {
        return ffmpeg;
    }

    String ytdlp() {
        return ytdlp;
    }

    int maxSeconds() {
        return maxSeconds;
    }

    int timeoutSeconds() {
        return timeoutSeconds;
    }

    boolean autoInstall() {
        return autoInstall;
    }

    /** Лимит каталога: 50 треков по ~3 МБ — это уже ~150 МБ пака. */
    int maxTracks() {
        return maxTracks;
    }

    /** {@code auto} (голос, если он есть), {@code voice} или {@code pack}. */
    String backend() {
        return backend == null ? "auto" : backend.trim().toLowerCase(java.util.Locale.ROOT);
    }

    /** Куда складываются Opus-версии треков для голосового чата. */
    Path voiceDir() {
        File data = plugin.getDataFolder();
        return (data == null ? new File("music/voice") : new File(data, "music/voice"))
                .toPath().toAbsolutePath().normalize();
    }

    /**
     * Куда плагин складывает скачанные программы. Внутри папки плагина — значит
     * при переносе сервера ничего не теряется и не настраивается заново.
     */
    Path binDir() {
        File data = plugin.getDataFolder();
        return (data == null ? new File("music/bin") : new File(data, "music/bin"))
                .toPath().toAbsolutePath().normalize();
    }

    /**
     * Сюда можно положить аудиофайл руками (mp3, ogg, m4a, wav, opus) и добавить его
     * командой {@code /f8 music "Название" "имя-файла"} — без ссылок и без yt-dlp.
     */
    Path incomingDir() {
        File data = plugin.getDataFolder();
        return (data == null ? new File("music/incoming") : new File(data, "music/incoming"))
                .toPath().toAbsolutePath().normalize();
    }

    /**
     * Пересобирать пак силами CraftEngine. У большинства серверов пак раздаёт он:
     * папка пака лежит в {@code plugins/CraftEngine/resources/}, а ссылку выдаёт его
     * собственный HTTP-сервер — тогда {@code pack-url} не нужен вовсе.
     */
    boolean craftengineReload() {
        return craftengineReload;
    }

    Path folder() {
        return folder;
    }

    Path zip() {
        return zip;
    }

    /** Есть ли папка пака: без неё музыку некуда положить. */
    boolean available() {
        return folder != null && Files.isDirectory(folder);
    }

    Path soundsJson() {
        return folder == null ? null : folder.resolve("assets").resolve(NAMESPACE).resolve("sounds.json");
    }

    Path soundsDir() {
        return folder == null ? null : folder.resolve("assets").resolve(NAMESPACE).resolve("sounds").resolve("music");
    }

    /**
     * Пересобрать пак: сложить все треки в {@code assets/f8music}, переписать
     * sounds.json и заархивировать папку. Возвращает строки отчёта для игрока.
     */
    List<String> rebuild(MusicSongs songs) {
        List<String> report = new ArrayList<>();
        if (!available()) {
            report.add(messages.text("pack-no-folder", "folder", folder == null ? "?" : folder));
            report.add(messages.text("pack-no-folder-hint"));
            return report;
        }

        Path soundsDir = soundsDir();
        try {
            Files.createDirectories(soundsDir);
        } catch (IOException error) {
            report.add(messages.text("pack-mkdir-failed",
                    "path", soundsDir, "error", error.getMessage()));
            return report;
        }

        List<MusicSongs.Song> all = songs.list();
        int copied = 0;
        for (MusicSongs.Song song : all) {
            if (!song.fileExists()) continue;
            try {
                Files.copy(song.file(), soundsDir.resolve(song.id() + ".ogg"),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                copied++;
            } catch (IOException error) {
                report.add(messages.text("pack-copy-failed",
                        "id", song.id(), "error", error.getMessage()));
            }
        }

        // Осиротевшие звуки убираем: удалённый трек не должен занимать место в паке.
        try (Stream<Path> files = Files.list(soundsDir)) {
            for (Path path : files.toList()) {
                String name = path.getFileName().toString();
                if (!name.endsWith(".ogg")) continue;
                String id = name.substring(0, name.length() - 4);
                if (songs.byId(id) == null) Files.deleteIfExists(path);
            }
        } catch (IOException error) {
            report.add(messages.text("pack-orphan-failed", "error", error.getMessage()));
        }

        try {
            writeSoundsJson(all);
        } catch (IOException error) {
            report.add(messages.text("pack-sounds-failed", "error", error.getMessage()));
            return report;
        }

        if (zip == null) {
            report.add(messages.text("pack-no-zip"));
            return report;
        }
        try {
            zipFolder();
            report.add(messages.text("pack-rebuilt",
                    "file", zip.getFileName(), "count", copied));
            report.add(messages.text("pack-sha1", "hash", sha1()));
            if (url().isEmpty()) {
                report.add(messages.text("pack-url-empty"));
                report.add(messages.text("pack-url-empty-hint"));
            } else {
                report.add(messages.text("pack-url-ready", "url", url()));
            }
        } catch (IOException error) {
            report.add(messages.text("pack-zip-failed", "error", error.getMessage()));
        }
        return report;
    }

    /** sounds.json нашего namespace: событие на каждый трек, потоковое воспроизведение. */
    private void writeSoundsJson(List<MusicSongs.Song> songs) throws IOException {
        StringBuilder json = new StringBuilder("{\n  \"music\": {");
        boolean first = true;
        for (MusicSongs.Song song : songs) {
            if (!song.fileExists()) continue;
            if (!first) json.append(',');
            first = false;
            json.append("\n    \"").append(song.id()).append("\": {\n")
                    .append("      \"category\": \"records\",\n")
                    .append("      \"sounds\": [ { \"name\": \"music/").append(song.id())
                    .append("\", \"stream\": true } ]\n")
                    .append("    }");
        }
        json.append(first ? "}\n}\n" : "\n  }\n}\n");

        Path target = soundsJson();
        Files.createDirectories(target.getParent());
        Files.writeString(target, json.toString(), StandardCharsets.UTF_8);
    }

    private void zipFolder() throws IOException {
        Files.createDirectories(zip.getParent());
        Path folderPath = folder.toAbsolutePath().normalize();
        Path zipPath = zip.toAbsolutePath().normalize();
        try (OutputStream stream = Files.newOutputStream(zipPath);
             ZipOutputStream out = new ZipOutputStream(stream)) {
            List<Path> files;
            try (Stream<Path> walk = Files.walk(folderPath)) {
                files = walk.filter(Files::isRegularFile)
                        .filter(path -> !path.toAbsolutePath().normalize().equals(zipPath))
                        .sorted(Comparator.comparing(Path::toString))
                        .toList();
            }
            for (Path path : files) {
                String name = folderPath.relativize(path).toString().replace('\\', '/');
                out.putNextEntry(new ZipEntry(name));
                Files.copy(path, out);
                out.closeEntry();
            }
        }
    }

    private String sha1() {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-1");
            byte[] hash = digest.digest(Files.readAllBytes(zip));
            StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte b : hash) hex.append(String.format("%02x", b));
            return hex.toString();
        } catch (Exception error) {
            return "?";
        }
    }
}
