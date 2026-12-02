package com.yourserver.adaptation;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.DyeColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.FurnaceRecipe;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.ShapelessRecipe;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Кассета: один предмет и семнадцать моделей из ресурспака — чистая и по одной на
 * каждый краситель.
 *
 * <h2>Крафт (бесформенный)</h2>
 * Незерский кирпич (предмет, не блок), золотой самородок, бумага и сушёная ламинария
 * (предмет, не блок) дают чистую «Кассету». Если в сетку положить ещё и краситель,
 * сразу получается окрашенная кассета. Готовую кассету любого цвета можно перекрасить:
 * она плюс краситель в сетке — и новый цвет с новым названием.
 *
 * <h2>Запись</h2>
 * Записывают кассету в АПВШ: кассета в слот бумаги, пластинки (до пяти) — в слоты
 * наполнения. Песни хранятся в самом предмете списком материалов пластинок, а номер
 * звучащей песни — отдельным числом. Поэтому кассета, вынутая из блока и вставленная
 * обратно, продолжает с той же песни. Записанную кассету перезаписать нельзя, и она
 * получает блеск зачарования.
 *
 * <h2>Описание</h2>
 * Песни идут списком: звучащая — белая подчёркнутая с «▶» в начале, остальные серые.
 * Порядок строк в описании не меняется никогда — переезжает только отметка.
 */
final class Cassette {

    /** Больше пяти песен в кассету не влезает: столько слотов наполнения в АПВШ. */
    static final int MAX_TRACKS = 5;

    /**
     * Отметка звучащей песни. Только сам треугольник и пробел: с селектором
     * варианта (VS16, U+FE0F) клиент рисует лишний квадратик рядом.
     */
    static final String MARKER = "\u25B6 ";
    /** Селектор варианта: в тексте отметки его быть не должно (проверяется тестом). */
    static final String VARIATION_SELECTOR = "\uFE0F";

    /**
     * Материал-основа. Внешний вид целиком задаёт модель из ресурспака, поэтому
     * важен не материал, а модель и метка в NBT.
     */
    static final Material MATERIAL = Material.PAPER;

    /** Что нужно в сетке, кроме красителя: незерский кирпич, самородок, бумага, ламинария. */
    private static final List<Material> BASE = List.of(
            Material.NETHER_BRICK, Material.GOLD_NUGGET, Material.PAPER, Material.DRIED_KELP);

    /** Имя модели в ресурспаке для каждого красителя. */
    private static final Map<DyeColor, String> SLUGS = new EnumMap<>(DyeColor.class);
    /** Прилагательное в названии: «Зелёная кассета». */
    private static final Map<DyeColor, String> ADJECTIVES = new EnumMap<>(DyeColor.class);

    static {
        put(DyeColor.WHITE, "white", "Белая");
        put(DyeColor.ORANGE, "orange", "Оранжевая");
        put(DyeColor.MAGENTA, "purple", "Пурпурная");
        put(DyeColor.LIGHT_BLUE, "light_blue", "Голубая");
        put(DyeColor.YELLOW, "yellow", "Жёлтая");
        put(DyeColor.LIME, "lime", "Лаймовая");
        put(DyeColor.PINK, "pink", "Розовая");
        put(DyeColor.GRAY, "gray", "Серая");
        put(DyeColor.LIGHT_GRAY, "light_gray", "Светло-серая");
        put(DyeColor.CYAN, "turquoise", "Бирюзовая");
        put(DyeColor.PURPLE, "lilac", "Сиреневая");
        put(DyeColor.BLUE, "blue", "Синяя");
        put(DyeColor.BROWN, "brown", "Коричневая");
        put(DyeColor.GREEN, "green", "Зелёная");
        put(DyeColor.RED, "red", "Красная");
        put(DyeColor.BLACK, "black", "Чёрная");
    }

    /** Цвет кассеты: без него не отличить модели друг от друга. */
    private static final NamespacedKey COLOR_KEY = new NamespacedKey("f8resurs", "kasseta_color");
    /** Записанные песни: материалы пластинок через запятую, в порядке записи. */
    private static final NamespacedKey TRACKS_KEY = new NamespacedKey("f8resurs", "kasseta_tracks");
    /** Номер звучащей песни. Хранится в предмете — поэтому кассета помнит, где встала. */
    private static final NamespacedKey INDEX_KEY = new NamespacedKey("f8resurs", "kasseta_index");
    /** Номер записи: по нему кассета находится в data/kassety.yml. */
    private static final NamespacedKey ID_KEY = new NamespacedKey("f8resurs", "kasseta_id");

    private static void put(DyeColor color, String slug, String adjective) {
        SLUGS.put(color, slug);
        ADJECTIVES.put(color, adjective);
    }

    /** Хвост имени модели: {@code green} у зелёного красителя. */
    static String slug(DyeColor color) {
        if (color == null) return "";
        String slug = SLUGS.get(color);
        return slug == null ? "" : slug;
    }

    /** Имя модели: {@code kasseta} без красителя, иначе {@code kasseta_<цвет>}. */
    static String model(DyeColor color) {
        String slug = slug(color);
        return slug.isEmpty() ? "kasseta" : "kasseta_" + slug;
    }

    /** Название предмета: «Кассета» или «Зелёная кассета». */
    static String name(DyeColor color) {
        if (color == null) return "Кассета";
        String adjective = ADJECTIVES.get(color);
        return adjective == null ? "Кассета" : adjective + " кассета";
    }

    /** Краситель для этого цвета: {@code DyeColor.GREEN} → {@code GREEN_DYE}. */
    static Material dye(DyeColor color) {
        return Material.valueOf(color.name() + "_DYE");
    }

    /** Ингредиенты крафта без красителя — в том же порядке, что в описании. */
    static List<Material> base() {
        return BASE;
    }

    // ===== ПЕСНИ =====

    /** Следующая песня по кругу: после последней снова первая. */
    static int nextIndex(int index, int size) {
        if (size <= 0) return 0;
        int safe = index < 0 ? 0 : index % size;
        return (safe + 1) % size;
    }

    /** Предыдущая песня по кругу: с первой — на последнюю. */
    static int previousIndex(int index, int size) {
        if (size <= 0) return 0;
        int safe = index < 0 ? 0 : index % size;
        return (safe - 1 + size) % size;
    }

    /** Песни в строку — так они и лежат в предмете. */
    static String encodeTracks(List<Material> tracks) {
        if (tracks == null || tracks.isEmpty()) return "";
        StringBuilder text = new StringBuilder();
        for (Material material : tracks) {
            if (material == null || material == Material.AIR) continue;
            if (text.length() > 0) text.append(',');
            text.append(material.name());
        }
        return text.toString();
    }

    /** Строка из предмета обратно в песни; чужие/пропавшие материалы пропускаются. */
    static List<Material> decodeTracks(String raw) {
        List<Material> tracks = new ArrayList<>();
        if (raw == null || raw.isBlank()) return tracks;
        for (String part : raw.split(",")) {
            String name = part.trim();
            if (name.isEmpty()) continue;
            Material material;
            try {
                material = Material.valueOf(name);
            } catch (IllegalArgumentException ex) {
                continue;
            }
            if (material == Material.AIR) continue;
            tracks.add(material);
            if (tracks.size() >= MAX_TRACKS) break;
        }
        return tracks;
    }

    /** Песни записанной кассеты; пустой список — кассета чистая. */
    static List<Material> tracks(ItemStack item) {
        if (item == null) return List.of();
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return List.of();
        String raw = meta.getPersistentDataContainer().get(TRACKS_KEY, PersistentDataType.STRING);
        return decodeTracks(raw);
    }

    /** Записана ли кассета хоть одной песней. */
    static boolean isRecorded(ItemStack item) {
        return !tracks(item).isEmpty();
    }

    /** Номер звучащей песни; 0, если кассета чистая. */
    static int index(ItemStack item) {
        int size = tracks(item).size();
        if (size <= 0) return 0;
        ItemMeta meta = item.getItemMeta();
        Integer stored = meta == null ? null
                : meta.getPersistentDataContainer().get(INDEX_KEY, PersistentDataType.INTEGER);
        if (stored == null || stored < 0) return 0;
        return stored % size;
    }

    /** Материал пластинки, которая звучит сейчас; {@code null} — кассета чистая. */
    static Material currentDisc(ItemStack item) {
        List<Material> list = tracks(item);
        if (list.isEmpty()) return null;
        int i = index(item);
        return i >= 0 && i < list.size() ? list.get(i) : list.get(0);
    }

    /** Номер записи в data/kassety.yml; {@code null} — кассета ещё не записана. */
    static String id(ItemStack item) {
        if (item == null) return null;
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return null;
        return meta.getPersistentDataContainer().get(ID_KEY, PersistentDataType.STRING);
    }

    // ===== СОЗДАНИЕ И ЗАПИСЬ =====

    /** Цвет по метке в предмете; {@code null} — чистая кассета. */
    static DyeColor colorOf(ItemStack item) {
        if (!is(item)) return null;
        String raw = item.getItemMeta().getPersistentDataContainer().get(COLOR_KEY, PersistentDataType.STRING);
        if (raw == null || raw.isEmpty()) return null;
        try {
            return DyeColor.valueOf(raw);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    /** Готовая кассета: белое название без курсива и модель под цвет. */
    static ItemStack create(DyeColor color) {
        ItemStack item = new ItemStack(MATERIAL);
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return item;
        meta.itemName(Component.text(name(color), NamedTextColor.WHITE).decoration(TextDecoration.ITALIC, false));
        meta.setItemModel(new NamespacedKey("f8resurs", model(color)));
        meta.getPersistentDataContainer().set(COLOR_KEY, PersistentDataType.STRING, color == null ? "" : color.name());
        item.setItemMeta(meta);
        return item;
    }

    /** Это кассета (любого цвета), а не обычная бумага. */
    static boolean is(ItemStack item) {
        if (item == null || item.getType() != MATERIAL) return false;
        ItemMeta meta = item.getItemMeta();
        return meta != null && meta.getPersistentDataContainer().has(COLOR_KEY, PersistentDataType.STRING);
    }

    /**
     * Записать песни в чистую кассету. Возвращает новый предмет; исходный не меняется.
     * Пустой список или уже записанная кассета — возвращается тот же предмет без песен.
     */
    static ItemStack record(ItemStack cassette, List<Material> tracks) {
        List<Material> list = new ArrayList<>();
        if (tracks != null) {
            for (Material material : tracks) {
                if (material == null || material == Material.AIR || DiscTracks.trackOf(material) == null) continue;
                list.add(material);
                if (list.size() >= MAX_TRACKS) break;
            }
        }
        if (list.isEmpty()) return cassette;
        ItemStack result = cassette.clone();
        ItemMeta meta = result.getItemMeta();
        if (meta == null) return cassette;
        meta.getPersistentDataContainer().set(TRACKS_KEY, PersistentDataType.STRING, encodeTracks(list));
        meta.getPersistentDataContainer().set(INDEX_KEY, PersistentDataType.INTEGER, 0);
        if (meta.getPersistentDataContainer().get(ID_KEY, PersistentDataType.STRING) == null) {
            meta.getPersistentDataContainer().set(ID_KEY, PersistentDataType.STRING, UUID.randomUUID().toString());
        }
        decorate(meta, colorOf(cassette), list, 0);
        result.setItemMeta(meta);
        return result;
    }

    /** Перевести кассету на следующую песню (по кругу). Исходный предмет не меняется. */
    static ItemStack advance(ItemStack cassette) {
        List<Material> list = tracks(cassette);
        if (list.isEmpty()) return cassette;
        return withIndex(cassette, list, nextIndex(index(cassette), list.size()));
    }

    /** Тот же предмет с другим номером звучащей песни: список строк не переставляется. */
    private static ItemStack withIndex(ItemStack cassette, List<Material> tracks, int index) {
        ItemStack result = cassette.clone();
        ItemMeta meta = result.getItemMeta();
        if (meta == null) return cassette;
        meta.getPersistentDataContainer().set(INDEX_KEY, PersistentDataType.INTEGER, index);
        decorate(meta, colorOf(cassette), tracks, index);
        result.setItemMeta(meta);
        return result;
    }

    /** Перевести кассету на предыдущую песню (шифт + ПКМ). Порядок строк не меняется. */
    static ItemStack previous(ItemStack cassette) {
        List<Material> list = tracks(cassette);
        if (list.isEmpty()) return cassette;
        return withIndex(cassette, list, previousIndex(index(cassette), list.size()));
    }

    /**
     * Название и описание: песни идут в порядке записи и местами не меняются;
     * переезжает только отметка — белая подчёркнутая строка с «▶».
     */
    private static void decorate(ItemMeta meta, DyeColor color, List<Material> tracks, int index) {
        meta.itemName(Component.text(name(color), NamedTextColor.WHITE).decoration(TextDecoration.ITALIC, false));
        List<Component> lore = new ArrayList<>();
        for (int i = 0; i < tracks.size(); i++) {
            Component title = DiscTracks.title(tracks.get(i)).decoration(TextDecoration.ITALIC, false);
            if (i == index) {
                lore.add(Component.text(MARKER, NamedTextColor.WHITE).decoration(TextDecoration.ITALIC, false)
                        .append(title.color(NamedTextColor.WHITE).decoration(TextDecoration.UNDERLINED, true)));
            } else {
                lore.add(title.color(NamedTextColor.GRAY));
            }
        }
        meta.lore(lore.isEmpty() ? null : lore);
        // Записанная кассета блестит, как зачарованная: видно, что на ней что-то есть.
        meta.setEnchantmentGlintOverride(!tracks.isEmpty());
    }

    // ===== КРАФТ =====

    /**
     * Регистрирует крафты: чистая кассета, кассета сразу с красителем и перекраска
     * готовой. Ключи удаляются перед добавлением, чтобы /reload не ловил дубли.
     */
    void registerRecipes() {
        List<String> keys = new ArrayList<>();
        keys.add("kasseta");
        for (DyeColor color : DyeColor.values()) {
            keys.add("kasseta_" + slug(color));
            keys.add("kasseta_paint_" + slug(color));
        }
        for (String key : keys) {
            NamespacedKey id = new NamespacedKey(plugin, key);
            if (Bukkit.getRecipe(id) != null) Bukkit.removeRecipe(id);
        }

        // 1. Чистая кассета: кирпич + самородок + бумага + ламинария.
        add(new NamespacedKey(plugin, "kasseta"), create(null), baseChoices());

        // Любая готовая кассета — как ингредиент перекраски.
        List<ItemStack> everyCassette = new ArrayList<>();
        for (DyeColor color : DyeColor.values()) everyCassette.add(create(color));
        everyCassette.add(create(null));
        RecipeChoice anyCassette = new RecipeChoice.ExactChoice(everyCassette.toArray(new ItemStack[0]));

        for (DyeColor color : DyeColor.values()) {
            String slug = slug(color);
            RecipeChoice dye = new RecipeChoice.MaterialChoice(dye(color));

            // 2. Кассета сразу с красителем: те же четыре ингредиента плюс краситель.
            List<RecipeChoice> fresh = new ArrayList<>(baseChoices());
            fresh.add(dye);
            add(new NamespacedKey(plugin, "kasseta_" + slug), create(color), fresh);

            // 3. Перекраска готовой кассеты любого цвета.
            add(new NamespacedKey(plugin, "kasseta_paint_" + slug), create(color), List.of(anyCassette, dye));
        }
    }

    /**
     * Плавка: любая кассета — чистая, окрашенная, записанная — в печке превращается
     * в обычный незерский кирпич (предмет, не блок).
     *
     * <p>Основной рецепт ловит любую кассету предикатом: у записанных кассет своё
     * описание и список песен, точным совпадением предмета их не поймать. Дополнительно
     * регистрируются точные рецепты на все семнадцать чистых/окрашенных вариантов —
     * на случай, если сервер не умеет предикат в печке.
     */
    void registerSmelting() {
        NamespacedKey anyKey = new NamespacedKey(plugin, "kasseta_smelt");
        if (Bukkit.getRecipe(anyKey) != null) Bukkit.removeRecipe(anyKey);
        ItemStack brick = new ItemStack(Material.NETHER_BRICK);
        try {
            Bukkit.addRecipe(new FurnaceRecipe(anyKey, brick,
                    RecipeChoice.predicateChoice(Cassette::is, create(null)), 0.1F, 200));
        } catch (Throwable error) {
            // Сервер мог не принять предикат в печке — это не повод падать всему плагину.
            plugin.getLogger().log(java.util.logging.Level.WARNING,
                    "Печка: плавка любой кассеты не зарегистрировалась (предикат не принят), "
                            + "останутся точные рецепты на чистые и окрашенные", error);
        }

        addSmelting("kasseta_smelt_plain", create(null), brick);

        for (DyeColor color : DyeColor.values()) {
            addSmelting("kasseta_smelt_" + slug(color), create(color), brick);
        }
    }

    private void addSmelting(String keyName, ItemStack input, ItemStack result) {
        NamespacedKey key = new NamespacedKey(plugin, keyName);
        if (Bukkit.getRecipe(key) != null) Bukkit.removeRecipe(key);
        Bukkit.addRecipe(new FurnaceRecipe(key, result.clone(),
                new RecipeChoice.ExactChoice(input), 0.1F, 200));
    }

    /**
     * Четыре ингредиента без красителя. Бумага — точным предметом: иначе кассета
     * (она тоже сделана из бумаги) сошла бы за бумагу.
     */
    private static List<RecipeChoice> baseChoices() {
        List<RecipeChoice> choices = new ArrayList<>();
        for (Material material : BASE) {
            choices.add(material == Material.PAPER
                    ? new RecipeChoice.ExactChoice(new ItemStack(Material.PAPER))
                    : new RecipeChoice.MaterialChoice(material));
        }
        return choices;
    }

    private void add(NamespacedKey key, ItemStack result, List<RecipeChoice> ingredients) {
        ShapelessRecipe recipe = new ShapelessRecipe(key, result);
        for (RecipeChoice choice : ingredients) recipe.addIngredient(choice);
        Bukkit.addRecipe(recipe);
    }

    private final Plugin plugin;

    Cassette(Plugin plugin) {
        this.plugin = plugin;
    }

    // ===== ВЗАИМОДЕЙСТВИЕ =====
}
