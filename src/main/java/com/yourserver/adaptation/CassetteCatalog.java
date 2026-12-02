package com.yourserver.adaptation;

import org.bukkit.Material;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Каталог записанных кассет: {@code data/kassety.yml}.
 *
 * <p>У каждой записи свой номер (он же лежит в самой кассете), поэтому файл знает про
 * кассету даже после того, как её унесли в сундук. Здесь видно, кто её записал, какие
 * песни на ней, какая песня звучит сейчас и в каких медных блоках она стоит.
 *
 * <p>Файл пишет только плагин: это данные, а не настройки, поэтому править руками
 * его не нужно — плагин сам обновляет строки при записи и при смене песни.
 */
final class CassetteCatalog {

    private final JavaPlugin plugin;
    private final File file;
    private final FileConfiguration data;
    private final BatchedYamlFile storage;

    CassetteCatalog(JavaPlugin plugin, AsyncTextWriter writer) {
        this.plugin = plugin;
        this.file = Layout.data(plugin, "kassety.yml").toFile();
        this.data = YamlConfiguration.loadConfiguration(file);
        try {
            this.data.options().setHeader(List.of(
                    "Записи кассет: номер, кто записал, песни, какая звучит сейчас и в каких блоках стоит.",
                    "Файл ведёт плагин — правки руками он перезапишет."));
        } catch (RuntimeException error) {
            // Шапка файла — удобство, а не необходимость: без неё каталог работает.
            plugin.getLogger().warning("kassety.yml: шапку не поставить: " + error.getMessage());
        }
        this.storage = new BatchedYamlFile(plugin, writer, file.toPath(), data::saveToString);
    }

    /** Новая запись: кто записал и какие песни. */
    void recorded(String id, String player, List<Material> tracks) {
        if (id == null || id.isBlank()) return;
        String path = "cassettes." + id + ".";
        data.set(path + "recorded-by", player == null ? "" : player);
        data.set(path + "recorded-at", java.time.Instant.now().toString());
        List<String> names = new ArrayList<>();
        for (Material material : tracks) {
            if (material != null) names.add(material.name());
        }
        data.set(path + "tracks", names);
        data.set(path + "playing-index", 0);
        data.set(path + "playing", names.isEmpty() ? null : names.get(0));
        storage.markDirty();
    }

    /** Какая песня звучит сейчас: обновляется и в руке, и в блоке. */
    void setPlaying(String id, List<Material> tracks, int index) {
        if (id == null || id.isBlank()) return;
        String path = "cassettes." + id + ".";
        if (!data.isConfigurationSection("cassettes." + id)) {
            // Кассета записана до появления каталога — заводим строку заново.
            data.set(path + "tracks", toNames(tracks));
        }
        data.set(path + "playing-index", index);
        data.set(path + "playing", index >= 0 && index < tracks.size() ? tracks.get(index).name() : null);
        storage.markDirty();
    }

    /** Кассета стоит в медном блоке (или ушла из него). */
    void setBlock(String id, String blockKey, boolean present) {
        if (id == null || id.isBlank() || blockKey == null) return;
        String path = "cassettes." + id + ".blocks";
        List<String> stored = data.getStringList(path);
        Set<String> blocks = new LinkedHashSet<>(stored);
        boolean changed = present ? blocks.add(blockKey) : blocks.remove(blockKey);
        if (!changed) return;
        data.set(path, new ArrayList<>(blocks));
        storage.markDirty();
    }

    private static List<String> toNames(List<Material> tracks) {
        List<String> names = new ArrayList<>();
        for (Material material : tracks) {
            if (material != null) names.add(material.name());
        }
        return names;
    }

    /** Записать файл сейчас (выключение сервера). */
    void flush() {
        storage.flushBlocking();
    }
}
