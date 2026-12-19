package com.yourserver.adaptation;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.configuration.file.YamlConfiguration;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Неизменяемые настройки оформления и сообщений из settings/medals.yml. */
final class MedalSettings {
    record Style(String label, String rarity, TextColor end) { }
    /** Автоматическая медаль из settings/medals.yml: пустые название/заслуги отключают выдачу. */
    record SandwichSpec(ProfileMedal.Metal metal, String title, List<String> reasons, boolean filled) {
        static SandwichSpec disabled(ProfileMedal.Metal metal) { return new SandwichSpec(metal, "", List.of(), false); }
    }
    /**
     * Автоматическая медаль за напитки из раздела {@code napitki:} (синоним — {@code drinks:}).
     *
     * <p>{@code trigger} — условие выдачи:
     * <ul>
     *   <li>{@code drink-made} — сделал напиток {@code drink} (по умолчанию — сам ключ);</li>
     *   <li>{@code flawless-alcohol} — сделал алкогольный напиток безупречного качества;</li>
     *   <li>{@code all-flawless-wines} — сделал безупречные бутылки всех видов вина;</li>
     *   <li>{@code rum-in-ocean} — выпил пиратский ром, находясь в океане;</li>
     *   <li>{@code drunk-max} — дошёл до предела шкалы опьянения.</li>
     * </ul>
     */
    record DrinkSpec(String source, String trigger, String drink, boolean alcoholOnly,
                     ProfileMedal.Metal metal, String title, List<String> reasons, boolean filled) { }

    /** Все условия, которые понимает плагин. */
    static final Set<String> TRIGGERS = Set.of(
            "drink-made", "flawless-alcohol", "all-flawless-wines", "rum-in-ocean", "drunk-max", "clink");

    private final Map<ProfileMedal.Metal, Style> styles;
    private final Map<String, String> messages;
    final String astronomyTitle;
    final List<String> astronomyReasons;
    final SandwichSpec sandwichAllKinds;
    final SandwichSpec sandwichIceCaviar;
    private final Map<String, DrinkSpec> drinkMedals;

    ProfileMedal resin(String id) {
        String source = "resin_" + id;
        Text text = medalTexts.get(source);
        return text == null ? null : new ProfileMedal(java.util.UUID.randomUUID(), text.metal(), text.title(),
                text.reasons(), System.currentTimeMillis(), source);
    }
    /** Тексты медалей из файла: по source — то, что должно быть написано у игрока. */
    private final Map<String, Text> medalTexts;
    private final List<String> problems;

    private MedalSettings(Map<ProfileMedal.Metal, Style> styles, Map<String, String> messages, String title, List<String> reasons,
                          SandwichSpec sandwichAllKinds, SandwichSpec sandwichIceCaviar,
                          Map<String, DrinkSpec> drinkMedals, Map<String, Text> resin, List<String> problems) {
        this.styles = Map.copyOf(styles); this.messages = Map.copyOf(messages);
        astronomyTitle = title; astronomyReasons = List.copyOf(reasons);
        this.sandwichAllKinds = sandwichAllKinds; this.sandwichIceCaviar = sandwichIceCaviar;
        // Порядок из файла важен: медали выдаются в том же порядке, что в medals.yml.
        this.drinkMedals = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(drinkMedals));
        this.problems = List.copyOf(problems);
        // Названия и заслуги всегда берутся из файла, а не запоминаются в профиле:
        // правка medals.yml должна быть видна в игре сразу.
        Map<String, Text> texts = new HashMap<>(resin);
        if (sandwichAllKinds.filled()) {
            texts.put(ProfileMedal.SANDWICH_ALL_KINDS,
                    new Text(sandwichAllKinds.metal(), sandwichAllKinds.title(), sandwichAllKinds.reasons()));
        }
        if (sandwichIceCaviar.filled()) {
            texts.put(ProfileMedal.SANDWICH_ICE_CAVIAR,
                    new Text(sandwichIceCaviar.metal(), sandwichIceCaviar.title(), sandwichIceCaviar.reasons()));
        }
        texts.put(ProfileMedal.FIRST_CONSTELLATION, new Text(ProfileMedal.Metal.COPPER, title, List.copyOf(reasons)));
        for (DrinkSpec spec : drinkMedals.values()) {
            if (spec.filled()) texts.put(spec.source(), new Text(spec.metal(), spec.title(), spec.reasons()));
        }
        this.medalTexts = Map.copyOf(texts);
    }

    /** Название, заслуги и металл медали с этим источником — как в файле. */
    private record Text(ProfileMedal.Metal metal, String title, List<String> reasons) { }

    /**
     * Медали игрока с текстом из файла: возвращает те, что надо переписать.
     * Пустой список — всё уже совпадает.
     */
    List<ProfileMedal> refreshAll(ProfileData data) {
        List<ProfileMedal> updated = new java.util.ArrayList<>();
        if (data == null) return updated;
        for (ProfileMedal medal : data.medals().values()) {
            ProfileMedal next = refresh(medal);
            if (next != null) updated.add(next);
        }
        return updated;
    }

    /** Тот же id и дата, но название, заслуги и металл — из файла. */
    ProfileMedal refresh(ProfileMedal medal) {
        if (medal == null || medal.source() == null || medal.source().isEmpty()) return null;
        Text text = medalTexts.get(medal.source());
        if (text == null) return null;
        if (text.metal() == medal.metal() && text.title().equals(medal.title()) && text.reasons().equals(medal.reasons())) {
            return null;
        }
        return new ProfileMedal(medal.id(), text.metal(), text.title(), text.reasons(), medal.awardedAt(), medal.source());
    }

    /** Проблемы отдельных медалей за напитки: одна кривая медаль не отменяет остальные. */
    List<String> problems() {
        return problems;
    }

    /** Медали за напитки в порядке файла. */
    Map<String, DrinkSpec> drinkMedals() {
        return drinkMedals;
    }

    static MedalSettings defaults() {
        Map<ProfileMedal.Metal, Style> styles = new EnumMap<>(ProfileMedal.Metal.class);
        styles.put(ProfileMedal.Metal.COPPER, new Style("Медная медаль", "Медную медаль", TextColor.color(0xCB8754)));
        styles.put(ProfileMedal.Metal.SILVER, new Style("Серебряная медаль", "Серебряную медаль", TextColor.color(0x71879F)));
        styles.put(ProfileMedal.Metal.GOLD, new Style("Золотая медаль", "Золотую медаль", TextColor.color(0xE6B94B)));
        Map<String, String> messages = new HashMap<>();
        messages.put("public", "{player} получил <green>[{rarity}]</green>!");
        messages.put("personal", "<green>Вы получили новую медаль!</green> Подробнее /profile.");
        messages.put("given", "<gray>Медаль «{title}» добавлена игроку {player}.</gray>");
        messages.put("taken", "<gray>У игрока {player} забрано медалей: {count}.</gray>");
        messages.put("list", "<gold>Медали игрока {player}:</gold>");
        messages.put("not-found", "<red>Медаль не найдена. Посмотрите /profile medal list.</red>");
        messages.put("reloaded", "<green>Настройки и медали перезагружены.</green>");
        messages.put("error", "<red>Изменение медалей не применено: {error}</red>");
        messages.put("pending-error", "<red>Медаль пока не удалось записать. Право на неё сохранено; обратитесь к администратору.</red>");
        messages.put("no-permission", "<red>Нет прав управлять медалями.</red>");
        return new MedalSettings(styles, messages, "Астрономия!", List.of("Собрано 1 созвездие."),
                SandwichSpec.disabled(ProfileMedal.Metal.GOLD), SandwichSpec.disabled(ProfileMedal.Metal.COPPER),
                Map.of(), Map.of(), List.of());
    }

    static MedalSettings load(Path file) throws Exception {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.loadFromString(Files.readString(file));
        List<String> problems = new java.util.ArrayList<>();
        MedalSettings defaults = defaults();
        Map<ProfileMedal.Metal, Style> styles = new EnumMap<>(ProfileMedal.Metal.class);
        for (ProfileMedal.Metal metal : ProfileMedal.Metal.values()) {
            String key = "types." + metal.name().toLowerCase(java.util.Locale.ROOT);
            Style fallback = defaults.style(metal);
            TextColor color = TextColor.fromHexString(yaml.getString(key + ".gradient-end", fallback.end().asHexString()));
            if (color == null) throw new IllegalArgumentException("Неверный цвет " + key);
            String label = ProfileText.clean(yaml.getString(key + ".label", fallback.label()));
            String rarity = ProfileText.clean(yaml.getString(key + ".rarity", fallback.rarity()));
            if (label.isEmpty() || rarity.isEmpty()) throw new IllegalArgumentException("Не заполнено название " + key);
            styles.put(metal, new Style(label, rarity, color));
        }
        Map<String, String> messages = new HashMap<>(defaults.messages);
        for (String name : messages.keySet()) messages.put(name, yaml.getString("messages." + name, messages.get(name)));
        String title = ProfileText.clean(yaml.getString("astronomy.title", defaults.astronomyTitle));
        List<String> reasons = yaml.isList("astronomy.reasons") ? yaml.getStringList("astronomy.reasons") : defaults.astronomyReasons;
        // Те же ограничения, что у выдаваемой медали; неправильный конфиг не заменит действующий.
        ProfileMedal validation = new ProfileMedal(java.util.UUID.randomUUID(), ProfileMedal.Metal.COPPER, title, reasons, 0, "");
        Map<String, Text> resin = new HashMap<>();
        var section = yaml.getConfigurationSection("smola");
        if (section != null) for (String id : section.getKeys(false)) {
            var metal = ProfileMedal.Metal.parse(section.getString(id + ".metal", ""));
            var medal = new ProfileMedal(java.util.UUID.randomUUID(), metal, section.getString(id + ".title"),
                    section.getStringList(id + ".reasons"), 0, "resin_" + id);
            if (medal.reasons().size() != metal.ordinal() + 1) throw new IllegalArgumentException("smola." + id);
            resin.put(medal.source(), new Text(metal, medal.title(), medal.reasons()));
        }
        MedalSettings settings = new MedalSettings(styles, messages, validation.title(), validation.reasons(),
                sandwichSpec(yaml, "sandwiches.all-kinds", ProfileMedal.Metal.GOLD),
                sandwichSpec(yaml, "sandwiches.ice-caviar", ProfileMedal.Metal.COPPER),
                drinkSpecs(yaml, problems), resin, problems);
        for (String key : messages.keySet()) settings.message(key, "Player", "Медную медаль", "Медаль", 1, "Ошибка");
        return settings;
    }

    /** Пустая секция отключает автовыдачу; частично заполненная считается ошибкой конфигурации. */
    private static SandwichSpec sandwichSpec(YamlConfiguration yaml, String root, ProfileMedal.Metal fallbackMetal) {
        ProfileMedal.Metal metal = fallbackMetal;
        String metalName = ProfileText.clean(yaml.getString(root + ".metal", ""));
        if (!metalName.isEmpty()) metal = ProfileMedal.Metal.parse(metalName);
        String title = ProfileText.clean(yaml.getString(root + ".title", ""));
        List<String> reasons = yaml.isList(root + ".reasons") ? yaml.getStringList(root + ".reasons") : List.of();
        reasons = reasons.stream().map(ProfileText::clean).filter(reason -> !reason.isEmpty()).toList();
        if (title.isEmpty() && reasons.isEmpty()) return SandwichSpec.disabled(metal);
        if (title.isEmpty() || reasons.isEmpty()) throw new IllegalArgumentException("Заполните и название, и заслуги " + root);
        new ProfileMedal(java.util.UUID.randomUUID(), metal, title, reasons, 0, ""); // Те же ограничения, что у выдаваемой медали.
        return new SandwichSpec(metal, title, reasons, true);
    }

    /**
     * Медали за напитки: раздел {@code napitki:} (синоним {@code drinks:}). Ключ — имя
     * медали, {@code when} — условие.
     * Пустые название и заслуги отключают выдачу, как у бутербродов: можно заготовить
     * список медалей и заполнять по одной.
     */
    private static Map<String, DrinkSpec> drinkSpecs(YamlConfiguration yaml, List<String> problems) {
        Map<String, DrinkSpec> specs = new LinkedHashMap<>();
        // Раздел называется napitki:; drinks: понимается как синоним. Если в файле
        // оказались оба, побеждает napitki: — владелец пишет именно там.
        for (String rootKey : List.of("drinks", "napitki")) {
            org.bukkit.configuration.ConfigurationSection section = yaml.getConfigurationSection(rootKey);
            if (section == null) continue;
            for (String rawId : section.getKeys(false)) {
                String root = rootKey + "." + rawId + ".";
                String id = ProfileText.clean(rawId);
                if (id.isEmpty()) continue;
                // Одна кривая медаль не должна отменять остальные: пишем проблему и идём дальше.
                try {
                    specs.put(id, drinkSpec(yaml, root, id));
                } catch (IllegalArgumentException ex) {
                    problems.add(rootKey + "." + id + ": " + ex.getMessage());
                }
            }
        }
        return specs;
    }

    private static DrinkSpec drinkSpec(YamlConfiguration yaml, String root, String id) {
        String triggerText = ProfileText.clean(yaml.getString(root + "when", ""));
        // Без when считаем, что медаль — за изготовление напитка с этим же id:
        // так владельцу достаточно дописать блок, не разбираясь в условиях.
        String trigger = triggerText.isEmpty() ? ("4oknutyy".equals(id) ? "clink" : "drink-made") : normalizeTrigger(triggerText);
        if (!TRIGGERS.contains(trigger)) {
            throw new IllegalArgumentException("неизвестное when «" + triggerText + "». Можно: "
                    + String.join(", ", TRIGGERS.stream().sorted().toList()));
        }
        String drink = ProfileText.clean(yaml.getString(root + "drink", id));
        boolean alcoholOnly = yaml.getBoolean(root + "alcohol", true);
        ProfileMedal.Metal metal = ProfileMedal.Metal.COPPER;
        String metalName = ProfileText.clean(yaml.getString(root + "metal", ""));
        if (!metalName.isEmpty()) metal = ProfileMedal.Metal.parse(metalName);
        String title = ProfileText.clean(yaml.getString(root + "title", ""));
        List<String> reasons = yaml.isList(root + "reasons")
                ? yaml.getStringList(root + "reasons").stream().map(ProfileText::clean)
                .filter(reason -> !reason.isEmpty()).toList()
                : List.of();
        String source = "drink_medal_" + id;
        if (title.isEmpty() && reasons.isEmpty()) {
            return new DrinkSpec(source, trigger, drink, alcoholOnly, metal, "", List.of(), false);
        }
        if (title.isEmpty() || reasons.isEmpty()) {
            throw new IllegalArgumentException("заполните и название, и заслуги");
        }
        // Те же ограничения, что у выдаваемой медали.
        new ProfileMedal(java.util.UUID.randomUUID(), metal, title, reasons, 0, "");
        return new DrinkSpec(source, trigger, drink, alcoholOnly, metal, title, reasons, true);
    }

    private static String normalizeTrigger(String text) {
        return ProfileText.clean(text).toLowerCase(Locale.ROOT).replace('_', '-').replace(' ', '-');
    }

    Style style(ProfileMedal.Metal metal) { return styles.get(metal); }

    Component title(String text, ProfileMedal.Metal metal) {
        int[] points = ProfileText.clean(text).codePoints().toArray();
        Component result = Component.empty().decorate(TextDecoration.BOLD).decoration(TextDecoration.ITALIC, false);
        TextColor end = style(metal).end();
        for (int i = 0; i < points.length; i++) {
            float t = points.length <= 1 ? 0 : (float) i / (points.length - 1);
            result = result.append(Component.text(new String(Character.toChars(points[i])), TextColor.lerp(t, NamedTextColor.WHITE, end))
                    .decorate(TextDecoration.BOLD).decoration(TextDecoration.ITALIC, false));
        }
        return result;
    }

    Component message(String key, String player, String rarity, String title, int count, String error) {
        return message(key, player, rarity, title, count, error, null);
    }

    Component message(String key, String player, String rarity, String title, int count, String error, HoverEvent<?> hover) {
        String template = messages.getOrDefault(key, "").replace("[{rarity}]", "<award>");
        Component rarityText = Component.text(rarity).hoverEvent(hover);
        Component award = Component.text("[" + rarity + "]").hoverEvent(hover);
        for (String placeholder : List.of("player", "rarity", "title", "count", "error")) template = template.replace("{" + placeholder + "}", "<" + placeholder + ">");
        return MiniMessage.miniMessage().deserialize(template,
                Placeholder.unparsed("player", player), Placeholder.component("rarity", rarityText), Placeholder.component("award", award),
                Placeholder.unparsed("title", title), Placeholder.unparsed("count", Integer.toString(count)), Placeholder.unparsed("error", error));
    }

    ProfileMedal migrate(ProfileMedal medal) {
        if (medal.source().equals(ProfileMedal.FIRST_CONSTELLATION) && medal.title().equals("Медная медаль")) {
            return new ProfileMedal(medal.id(), medal.metal(), astronomyTitle, astronomyReasons, medal.awardedAt(), medal.source());
        }
        return medal;
    }
}
