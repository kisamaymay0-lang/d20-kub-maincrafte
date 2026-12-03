package com.yourserver.adaptation;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Тексты музыки из конфига.
 *
 * <p>Всё, что игрок видит про музыку, читается из {@code settings/music.yml},
 * раздел {@code messages}. Ключи можно переименовывать как угодно — в тексте
 * подставляются {@code {name}}, {@code {time}}, {@code {count}}, {@code {max}},
 * {@code {folder}}, {@code {error}}.
 */
final class MusicMessages {

    private final JavaPlugin plugin;
    private final Map<String, String> defaults = new LinkedHashMap<>();
    private final List<String> defaultHelp = new ArrayList<>();
    private final List<String> defaultAdminHelp = new ArrayList<>();
    private final List<String> help = new ArrayList<>();
    private final List<String> helpAdmin = new ArrayList<>();

    private YamlConfiguration config = new YamlConfiguration();

    MusicMessages(JavaPlugin plugin) {
        this.plugin = plugin;

        defaults.put("no-config", "§cМузыка не подключена: нет settings/music.yml.");
        defaults.put("admin-only", "§cЭто делает администратор. Игрокам: §f/f8 music \"Название\"");
        defaults.put("no-permission", "§cЗаписывать музыку могут не все: нужно право §ff8.music§c.");
        defaults.put("only-player", "§cЗаписать пластинку может только игрок: она должна быть в руке.");
        defaults.put("busy", "§7Ваш предыдущий трек ещё качается — подождите чуть-чуть.");

        defaults.put("list-empty",
                "§7В каталоге пока пусто. Добавить: §f/f8 music \"Название\" \"ссылка\"");
        defaults.put("list-header", "§6Музыка сервера §7({count} из {max}):");
        defaults.put("list-line", "§7• §f{name} §8— §7{time}");
        defaults.put("list-hint", "§7Взять трек на пластинку в руке: §f/f8 music \"Название\"");

        defaults.put("unknown", "§cТрека «{name}» нет в каталоге.");
        defaults.put("unknown-hint",
                "§7Что уже есть: §f/f8 music list§7. Новый трек: §f/f8 music \"Название\" \"ссылка\"");
        defaults.put("need-disc", "§cВозьмите в руку пластинку — она станет этим треком.");
        defaults.put("already-exists", "§7Такой трек на сервере уже есть — беру его.");
        defaults.put("catalog-full", "§cКаталог заполнен: {count} из {max} треков.");
        defaults.put("catalog-full-hint",
                "§7Возьмите готовый: §f/f8 music list§7, либо попросите админа убрать лишнее: "
                        + "§f/f8 music remove \"Название\"");
        defaults.put("need-source",
                "§cНужна ссылка http(s) или имя файла из §f{folder}§c. Либо без ссылки: "
                        + "§f/f8 music \"Название готового трека\"");

        defaults.put("no-pack",
                "§cПапка ресурспака не найдена — а Plasmo Voice не подключён, поэтому музыку "
                        + "некуда положить.");
        defaults.put("no-pack-hint",
                "§7Поставьте Plasmo Voice и перезапустите сервер (тогда пак не нужен вообще) "
                        + "либо укажите §fmusic.pack-folder§7 в §fsettings/music.yml§7. "
                        + "Проверка: §f/f8 music check");
        defaults.put("install-warning",
                "§7Первый раз скачиваю yt-dlp и ffmpeg в папку плагина (~80 МБ) — это займёт "
                        + "пару минут, дальше будет быстро.");
        defaults.put("downloading", "§7Качаю «{name}»… §8(треков: {count}/{max})");

        defaults.put("applied",
                "§aГотово: пластинка в руке — «{name}» §7({time}). Её можно ставить в медный "
                        + "блок и записывать на кассету в АПВШ.");
        defaults.put("saved", "§7Треков в каталоге: {count} из {max}.");
        defaults.put("voice", "§7Трек пойдёт через Plasmo Voice — пак пересобирать не нужно.");
        defaults.put("pack-rebuild", "§7Собираю пак, чтобы музыку услышали все…");
        defaults.put("pack-sent", "§7Пак пересобран и отправлен всем, кто сейчас на сервере.");
        defaults.put("ce-reload", "§7Пак раздаёт CraftEngine — прошу его пересобрать…");
        defaults.put("pack-url-missing",
                "§eУкажите §fmusic.pack-url§e в §fsettings/music.yml§e — иначе игроки не скачают "
                        + "трек. Если пак раздаёт CraftEngine, поставьте "
                        + "§fmusic.craftengine-reload: true§e и путь к его папке в §fpack-folder§e.");

        defaults.put("pack-no-folder", "§cПапка пака не найдена: §f{folder}");
        defaults.put("pack-no-folder-hint",
                "§7Укажите её в §fsettings/music.yml§7 → §fmusic.pack-folder");
        defaults.put("pack-mkdir-failed", "§cНе удалось создать {path}: {error}");
        defaults.put("pack-copy-failed", "§c{id}.ogg не скопировался: {error}");
        defaults.put("pack-orphan-failed", "§7Старые звуки не убрались: {error}");
        defaults.put("pack-sounds-failed", "§csounds.json не записался: {error}");
        defaults.put("pack-no-zip",
                "§7Свой архив не собирается: §fmusic.pack-zip§7 пуст — пак отдаёт "
                        + "CraftEngine или ваш хостинг.");
        defaults.put("pack-rebuilt", "§aПак пересобран: §f{file}§a, треков — §f{count}");
        defaults.put("pack-sha1", "§7SHA-1: §f{hash}");
        defaults.put("pack-url-empty",
                "§eАдрес пака не задан: §fsettings/music.yml§7 → §fmusic.pack-url");
        defaults.put("pack-url-empty-hint",
                "§7Пока его нет, игроки не получат новую музыку автоматически.");
        defaults.put("pack-url-ready", "§7Игроки получат его по адресу §f{url}");
        defaults.put("pack-zip-failed", "§cАрхив не собрался: {error}");
        defaults.put("tool-ok", "§a{tool} §7— §f{version} §8({path})");
        defaults.put("tool-fail", "§c{tool} §7— §f{error}");

        defaults.put("error", "§cНе получилось: §f{error}");
        defaults.put("error-program",
                "§7Нужна сама программа: укажите полный путь в §fsettings/music.yml§7 → "
                        + "§fmusic.ytdlp§7 / §fmusic.ffmpeg§7, потом перезапустите сервер. "
                        + "Либо добавьте её в §fPATH§7. Проверка: §f/f8 music check");
        defaults.put("failed-file", "§cФайл не скачался.");
        defaults.put("failed-seconds", "§cНе смог прочитать длительность — нужен ogg-файл или рабочий ffmpeg.");
        defaults.put("too-long", "§cТрек длиннее {max} с — такой не берём.");
        defaults.put("save-failed", "§cТрек не сохранился, смотрите лог сервера.");

        defaults.put("removed", "§aТрек «{name}» убран. Пересоберите пак: §f/f8 music pack");
        defaults.put("removed-missing", "§cТакого трека нет: §f{name}");
        defaults.put("pack-building", "§7Собираю пак…");

        defaults.put("check-header", "§7Проверяю yt-dlp и ffmpeg…");
        defaults.put("check-sound-voice", "§aЗвук §7— через §fPlasmo Voice §7(ресурспак не нужен)");
        defaults.put("check-sound-pack",
                "§eЗвук §7— через §fресурспак §7(Plasmo Voice не подключён), папка: §f{folder}");
        defaults.put("check-done", "§7Если обе строки зелёные — музыка с YouTube запишется.");

        defaultHelp.add("§6Музыка на пластинках");
        defaultHelp.add("§f/f8 music list §7— что уже есть в каталоге сервера");
        defaultHelp.add("§f/f8 music \"название готового трека\" §7— взять его на пластинку в руке");
        defaultHelp.add("§f/f8 music \"название\" \"ссылка\" §7— добавить новый трек и получить его");
        defaultHelp.add("§7Ссылка: YouTube, Google Диск, Яндекс.Диск, Dropbox или прямой файл.");
        defaultHelp.add("§7Или файл из §fplugins/f8-plugin/music/incoming§7 — просто его имя.");

        defaultAdminHelp.add("§8/f8 music remove \"название\"§7 убрать, §8/f8 music pack§7 "
                + "пересобрать пак, §8/f8 music check§7 проверить программы");

        reload();
    }

    /** Перечитать раздел messages (после /f8 reload тоже). */
    void reload() {
        Path file = Layout.settings(plugin, "music.yml");
        config = YamlConfiguration.loadConfiguration(file.toFile());
        // У старых config-файлов раздела нет — дописываем его из ресурса, чтобы
        // тексты можно было править, а не искать в коде.
        if (!config.isConfigurationSection("messages") && appendDefaults(file)) {
            config = YamlConfiguration.loadConfiguration(file.toFile());
        }
        help.clear();
        help.addAll(lines("messages.help", defaultHelp));
        helpAdmin.clear();
        helpAdmin.addAll(lines("messages.help-admin", defaultAdminHelp));
    }

    /** Текст по ключу с подстановкой пар «имя, значение». */
    String text(String key, Object... pairs) {
        String value = config.getString("messages." + key);
        if (value == null || value.trim().isEmpty()) {
            value = defaults.getOrDefault(key, key);
        }
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            value = value.replace("{" + pairs[i] + "}", String.valueOf(pairs[i + 1]));
        }
        return value;
    }

    List<String> help() {
        return help;
    }

    List<String> helpAdmin() {
        return helpAdmin;
    }

    /** Дописать раздел messages из упакованного music.yml. true — файл изменён. */
    private boolean appendDefaults(Path file) {
        try (InputStream in = plugin.getResource("settings/music.yml")) {
            if (in == null) return false;
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            int at = text.indexOf("\n  messages:");
            if (at < 0) return false;
            String block = text.substring(at + 1);
            String current = Files.isRegularFile(file) ? Files.readString(file, StandardCharsets.UTF_8) : "";
            if (!current.isEmpty() && !current.endsWith("\n")) current = current + "\n";
            Files.writeString(file, current + block, StandardCharsets.UTF_8);
            return true;
        } catch (IOException | RuntimeException ignored) {
            return false;
        }
    }

    private List<String> lines(String path, List<String> fallback) {
        List<String> configured = config.getStringList(path);
        return configured.isEmpty() ? fallback : configured;
    }
}
