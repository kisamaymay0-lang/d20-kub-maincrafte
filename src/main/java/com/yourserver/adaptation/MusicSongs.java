package com.yourserver.adaptation;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Каталог своей музыки: {@code data/music/songs.yml} и сами файлы в
 * {@code data/music/files/<номер>.ogg}.
 *
 * <p>Файл — это данные, а не настройки: плагин пишет его сам, когда музыку
 * добавляют командой {@code /f8 music}. Отсюда же берутся названия и длительности,
 * которые видны в описании пластинки и кассеты.
 */
final class MusicSongs {

    /** Одна песня: номер в паке, название для игрока и длительность. */
    record Song(String id, String title, Path file, double seconds) {

        /** Длительность в тиках; минимум один тик, иначе трек не доиграет. */
        long ticks() {
            return CustomDisc.ticks(seconds);
        }

        String eventKey() {
            return CustomDisc.eventKey(id);
        }

        String token() {
            return CustomDisc.token(id);
        }

        Component titleComponent() {
            return Component.text(title, NamedTextColor.WHITE).decoration(TextDecoration.ITALIC, false);
        }

        boolean fileExists() {
            return file != null && Files.isRegularFile(file);
        }
    }

    /** Кириллица в латиницу: из названия получается годный номер трека. */
    private static final String[] FROM = {
            "а", "б", "в", "г", "д", "е", "ё", "ж", "з", "и", "й", "к", "л", "м", "н", "о", "п", "р",
            "с", "т", "у", "ф", "х", "ц", "ч", "ш", "щ", "ъ", "ы", "ь", "э", "ю", "я"
    };
    /** а..я без ё: ровно 32 буквы, индекс считается как ch - 'а'. */
    private static final String[] TO = {
            "a", "b", "v", "g", "d", "e", "zh", "z", "i", "y", "k", "l", "m", "n", "o", "p",
            "r", "s", "t", "u", "f", "h", "c", "ch", "sh", "sch", "", "y", "", "e", "yu", "ya"
    };

    private final JavaPlugin plugin;
    private final File file;
    private final Path filesDir;
    private final FileConfiguration data;
    private final BatchedYamlFile storage;
    private final Map<String, Song> songs = new LinkedHashMap<>();

    private static MusicSongs current;

    MusicSongs(JavaPlugin plugin, AsyncTextWriter writer) {
        this.plugin = plugin;
        this.file = Layout.data(plugin, "music/songs.yml").toFile();
        this.filesDir = Layout.data(plugin, "music/files");
        this.data = YamlConfiguration.loadConfiguration(file);
        this.storage = new BatchedYamlFile(plugin, writer, file.toPath(), data::saveToString);
        try {
            Files.createDirectories(filesDir);
        } catch (IOException error) {
            plugin.getLogger().warning("Музыка: не удалось создать папку " + filesDir + ": " + error.getMessage());
        }
        load();
        current = this;
    }

    /** Каталог этого запуска; до включения плагина его нет. */
    static MusicSongs instance() {
        return current;
    }

    private void load() {
        songs.clear();
        ConfigurationSection root = data.getConfigurationSection("songs");
        if (root == null) return;
        for (String id : root.getKeys(false)) {
            String title = root.getString(id + ".title", id);
            double seconds = root.getDouble(id + ".seconds", 0.0D);
            Path path = filesDir.resolve(id + ".ogg");
            songs.put(id, new Song(id, title, path, seconds));
        }
    }

    Collection<Song> all() {
        return List.copyOf(songs.values());
    }

    /** Сколько треков в каталоге — по нему работает лимит сервера. */
    int size() {
        return songs.size();
    }

    List<Song> list() {
        return new ArrayList<>(songs.values());
    }

    Song byId(String id) {
        return id == null ? null : songs.get(id);
    }

    /** Песня по названию (без учёта регистра) — для {@code /f8 music remove}. */
    Song byTitle(String title) {
        if (title == null) return null;
        for (Song song : songs.values()) {
            if (song.title().equalsIgnoreCase(title.trim())) return song;
        }
        return null;
    }

    /**
     * Добавить трек: файл переезжает в {@code data/music/files/<номер>.ogg},
     * в каталог пишутся название и длительность.
     */
    Song add(String title, Path source, double seconds, String author) {
        String id = uniqueId(slug(title));
        Path target = filesDir.resolve(id + ".ogg");
        try {
            Files.createDirectories(filesDir);
            Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException error) {
            plugin.getLogger().warning("Музыка: не удалось сохранить " + target + ": " + error.getMessage());
            return null;
        }
        Song song = new Song(id, title.trim(), target, seconds);
        songs.put(id, song);
        save(song, author);
        return song;
    }

    /** Убрать трек из каталога и удалить файл. */
    boolean remove(Song song) {
        if (song == null) return false;
        songs.remove(song.id());
        try {
            Files.deleteIfExists(song.file());
        } catch (IOException error) {
            plugin.getLogger().warning("Музыка: файл " + song.file() + " не удалился: " + error.getMessage());
        }
        data.set("songs." + song.id(), null);
        storage.markDirty();
        return true;
    }

    private void save(Song song, String author) {
        String path = "songs." + song.id() + ".";
        data.set(path + "title", song.title());
        data.set(path + "seconds", song.seconds());
        data.set(path + "author", author == null ? "" : author);
        data.set(path + "added-at", java.time.Instant.now().toString());
        storage.markDirty();
    }

    void flush() {
        storage.flushBlocking();
    }

    /** Свободный номер: {@code lava}, {@code lava-2}, {@code lava-3}… */
    private String uniqueId(String base) {
        if (!songs.containsKey(base)) return base;
        for (int i = 2; i < 1000; i++) {
            String candidate = base + "-" + i;
            if (!songs.containsKey(candidate)) return candidate;
        }
        return base + "-" + System.currentTimeMillis();
    }

    /** Название → номер трека: латиница, цифры и дефисы. */
    static String slug(String title) {
        String text = title == null ? "" : title.toLowerCase(Locale.ROOT).trim();
        StringBuilder ascii = new StringBuilder(text.length());
        for (char ch : text.toCharArray()) {
            ascii.append(translit(ch));
        }
        String slug = ascii.toString()
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("^-+|-+$", "");
        if (slug.isEmpty()) slug = "track";
        return slug.length() > 32 ? slug.substring(0, 32).replaceAll("-+$", "") : slug;
    }

    private static String translit(char ch) {
        if (ch >= 'а' && ch <= 'я') {
            return TO[ch - 'а'];
        }
        if (ch == 'ё') return "yo";
        if (ch >= 'a' && ch <= 'z') return String.valueOf(ch);
        if (Character.isDigit(ch)) return String.valueOf(ch);
        if (ch == ' ') return "-";
        return "-";
    }

    /** Все токены песен — для подсказок и отчётов. */
    List<String> tokens() {
        List<String> tokens = new ArrayList<>();
        for (Song song : songs.values()) tokens.add(song.token());
        return tokens;
    }
}
