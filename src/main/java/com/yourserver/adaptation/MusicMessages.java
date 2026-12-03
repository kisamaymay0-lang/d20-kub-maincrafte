package com.yourserver.adaptation;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Тексты музыки из конфига.
 *
 * <p>Читается {@code settings/music.yml} → {@code music.messages}. Ключей мало и
 * только по делу: то, что игрок реально видит при записи пластинки и в каталоге.
 * Если ключа нет или значение пустое — берётся стандартный текст.
 *
 * <p>У раздела есть номер версии ({@code music.messages-version}): если в файле
 * лежит старый раздел (или его копии, налипшие прошлыми версиями), плагин один раз
 * заменяет его свежим — и дальше уже не трогает то, что правил владелец.
 */
final class MusicMessages {

    private static final String ROOT = "music.messages.";
    private static final int VERSION = 2;

    private final JavaPlugin plugin;
    private final String[] defaults;
    private final List<String> defaultHelp = new ArrayList<>();
    private final List<String> help = new ArrayList<>();

    private YamlConfiguration config = new YamlConfiguration();

    MusicMessages(JavaPlugin plugin) {
        this.plugin = plugin;

        this.defaults = new String[]{
                "downloading", "§7Качаю «{name}»… Это может занять некоторое время.",
                "applied", "§a«{name}» — пластинка в руке.",
                "busy", "§7Этот трек ещё качается, подождите.",
                "need-disc", "§cВозьмите пластинку в руку.",
                "unknown", "§cТакого трека нет: §f{name}",
                "no-source", "§cНужна ссылка: §f/f8 music \"название\" \"ссылка\"",
                "no-tracks", "§7В каталоге пусто. Записать: §f/f8 music \"название\" \"ссылка\"",
                "list-header", "§6Треки сервера:",
                "list-hint", "§7Клик по названию — пластинка в руке станет этим треком.",
                "full", "§cКаталог заполнен — освободите место на сервере.",
                "too-long", "§cТрек длиннее {max} с — не берём.",
                "error", "§cНе получилось: §f{error}",
                "no-permission", "§cНельзя: нет права §ff8.music",
                "only-player", "§cЭто только для игрока.",
                "no-pack", "§cПапки ресурспака нет, а Plasmo Voice не стоит — музыку некуда положить.",
        };

        defaultHelp.add("§6Записать песню:");
        defaultHelp.add("§f/f8 music \"название\" \"ссылка на YouTube видео\"");
        defaultHelp.add("§6Взять готовую из каталога:");
        defaultHelp.add("§f/f8 music list §7— и кликнуть название из списка");

        reload();
    }

    /** Перечитать раздел {@code music.messages} (после /f8 reload тоже). */
    void reload() {
        Path file = Layout.settings(plugin, "music.yml");
        config = YamlConfiguration.loadConfiguration(file.toFile());
        if (config.getInt("music.messages-version", 0) < VERSION && refresh(file)) {
            config = YamlConfiguration.loadConfiguration(file.toFile());
        }
        help.clear();
        List<String> configured = config.getStringList(ROOT + "help");
        help.addAll(configured.isEmpty() ? defaultHelp : configured);
    }

    /** Текст по ключу с подстановкой пар «имя, значение». */
    String text(String key, Object... pairs) {
        String value = config.getString(ROOT + key);
        if (value == null || value.trim().isEmpty()) value = fallback(key);
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            value = value.replace("{" + pairs[i] + "}", String.valueOf(pairs[i + 1]));
        }
        return value;
    }

    List<String> help() {
        return help;
    }

    private String fallback(String key) {
        for (int i = 0; i + 1 < defaults.length; i += 2) {
            if (defaults[i].equals(key)) return defaults[i + 1];
        }
        return key;
    }

    /**
     * Заменить раздел messages свежим из комплекта: старые версии дописывали его
     * к файлу по нескольку раз, и файл от этого пух. Всё, что выше раздела,
     * остаётся как было.
     */
    private boolean refresh(Path file) {
        if (!Files.isRegularFile(file)) return false;
        String block = resourceSection();
        if (block.isEmpty()) return false;
        try {
            String current = Files.readString(file, StandardCharsets.UTF_8);
            int fromVersion = current.indexOf("\n  messages-version:");
            int fromMessages = current.indexOf("\n  messages:");
            int cut;
            if (fromVersion >= 0 && fromMessages >= 0) cut = Math.min(fromVersion, fromMessages);
            else cut = Math.max(fromVersion, fromMessages);
            String head = cut < 0 ? current : current.substring(0, cut + 1);
            if (!head.isEmpty() && !head.endsWith("\n")) head = head + "\n";
            Files.writeString(file, head + block, StandardCharsets.UTF_8);
            return true;
        } catch (IOException | RuntimeException error) {
            plugin.getLogger().warning("music.yml: раздел messages не обновился: " + error.getMessage());
            return false;
        }
    }

    /** Раздел {@code messages-version} + {@code messages} из упакованного файла. */
    private String resourceSection() {
        try (InputStream in = plugin.getResource("settings/music.yml")) {
            if (in == null) return "";
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            int at = text.indexOf("\n  messages-version:");
            return at < 0 ? "" : text.substring(at + 1);
        } catch (IOException | RuntimeException error) {
            return "";
        }
    }
}
