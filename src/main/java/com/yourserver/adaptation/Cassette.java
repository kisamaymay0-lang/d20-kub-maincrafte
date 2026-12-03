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
 * наполнения. Песни хранятся в самом предмете списком токенов: имя материала
 * ванильной пластинки или {@code #<номер>} для своей музыки из пака. Номер звучащей
 * песни — отдельное число, поэтому кассета, вынутая из блока и вставленная обратно,
 * продолжает с той же песни. Записанную кассету перезаписать нельзя, и она получает
 * блеск зачарования.
 *
 * <p>Записанная кассета — уже другой материал ({@link #RECORDED_MATERIAL}): так её
 * не съедает ни один ванильный рецепт с бумагой, а печка точным рецептом отличает
 * записанную кассету от чистой.
 *
 * <h2>Описание</h2>
 * Песни идут списком в порядке записи: звучащая — белая подчёркнутая с «▶» в начале,
 * остальные серые. Порядок строк не меняется никогда — переезжает только отметка.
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
     * Материал чистой кассеты. Внешний вид целиком задаёт модель из ресурспака,
     * поэтому важен не материал, а модель и метка в NBT.
     */
    static final Material MATERIAL = Material.PAPER;

    /**
     * Материал записанной кассеты. Ванильных рецептов с осколком пластинки нет,
     * поэтому записанную кассету нельзя случайно потратить в крафте, а печка ловит
     * её одним рецептом — сколько бы песен в ней ни было.
     */
    static final Material RECORDED_MATERIAL = Material.DISC_FRAGMENT_5;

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
    /** Записанные песни: токены через запятую, в порядке записи. */
    private static final NamespacedKey TRACKS_KEY = new NamespacedKey("f8resurs", "kasseta_tracks");
    /** Номер звучащей песни. Хранится в предмете — поэтому кассета помнит, где встала. */
    private static final NamespacedKey INDEX_KEY = new NamespacedKey("f8resurs", "kasseta_index");
    /** Номер записи: по нему кассета находится в data/kassety.yml. */
    private static final NamespacedKey ID_KEY = new NamespacedKey("f8resurs", "kasseta_id");

    private final Plugin plugin;

    Cassette(Plugin plugin) {
        this.plugin = plugin;
    }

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
    static String encodeTracks(List<String> tracks) {
        if (tracks == null || tracks.isEmpty()) return "";
        StringBuilder text = new StringBuilder();
        for (String token : tracks) {
            if (token == null || token.isBlank()) continue;
            if (text.length() > 0) text.append(',');
            text.append(token.trim());
        }
        return text.toString();
    }

    /** Строка из предмета обратно в песни; чужие/пропавшие токены пропускаются. */
    static List<String> decodeTracks(String raw) {
        List<String> tracks = new ArrayList<>();
        if (raw == null || raw.isBlank()) return tracks;
        for (String part : raw.split(",")) {
            String token = part.trim();
            if (token.isEmpty()) continue;
            if (!isKnownToken(token)) continue;
            tracks.add(token);
            if (tracks.size() >= MAX_TRACKS) break;
        }
        return tracks;
    }

    /**
     * Токен известен: имя существующего материала пластинки или ссылка на свою
     * музыку {@code #<номер>}. Проверка без сервера — по имени, а не по предмету.
     */
    static boolean isKnownToken(String token) {
        if (token == null || token.isBlank()) return false;
        if (token.startsWith(CustomDisc.TOKEN_PREFIX)) {
            return token.length() > CustomDisc.TOKEN_PREFIX.length();
        }
        return DiscTracks.materialOrNull(token) != null;
    }

    /** Песни записанной кассеты; пустой список — кассета чистая. */
    static List<String> tracks(ItemStack item) {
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

    /** Токен песни, которая звучит сейчас; {@code null} — кассета чистая. */
    static String currentTrack(ItemStack item) {
        List<String> list = tracks(item);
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

    /** Готовая чистая кассета: белое название без курсива и модель под цвет. */
    static ItemStack create(DyeColor color) {
        ItemStack item = new ItemStack(MATERIAL);
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return item;
        base(meta, color);
        item.setItemMeta(meta);
        return item;
    }

    /** Это кассета (любого цвета, чистая или записанная), а не обычная бумага. */
    static boolean is(ItemStack item) {
        if (item == null) return false;
        Material type = item.getType();
        if (type != MATERIAL && type != RECORDED_MATERIAL) return false;
        ItemMeta meta = item.getItemMeta();
        return meta != null && meta.getPersistentDataContainer().has(COLOR_KEY, PersistentDataType.STRING);
    }

    /** Белое название, модель под цвет и метка цвета — общее у чистой и записанной. */
    private static void base(ItemMeta meta, DyeColor color) {
        meta.itemName(Component.text(name(color), NamedTextColor.WHITE).decoration(TextDecoration.ITALIC, false));
        meta.setItemModel(new NamespacedKey("f8resurs", model(color)));
        meta.getPersistentDataContainer().set(COLOR_KEY, PersistentDataType.STRING, color == null ? "" : color.name());
    }

    /**
     * Записать песни в чистую кассету. Возвращает новый предмет; исходный не меняется.
     * Пустой список или уже записанная кассета — возвращается тот же предмет.
     */
    static ItemStack record(ItemStack cassette, List<String> tracks) {
        List<String> list = new ArrayList<>();
        if (tracks != null) {
            for (String token : tracks) {
                if (token == null || token.isBlank()) continue;
                list.add(token.trim());
                if (list.size() >= MAX_TRACKS) break;
            }
        }
        if (list.isEmpty()) return cassette;

        DyeColor color = colorOf(cassette);
        ItemStack result = new ItemStack(RECORDED_MATERIAL, Math.max(1, cassette.getAmount()));
        ItemMeta meta = result.getItemMeta();
        if (meta == null) return cassette;
        base(meta, color);
        meta.getPersistentDataContainer().set(TRACKS_KEY, PersistentDataType.STRING, encodeTracks(list));
        meta.getPersistentDataContainer().set(INDEX_KEY, PersistentDataType.INTEGER, 0);
        String existingId = id(cassette);
        meta.getPersistentDataContainer().set(ID_KEY, PersistentDataType.STRING,
                existingId == null ? UUID.randomUUID().toString() : existingId);
        decorate(meta, color, list, 0);
        result.setItemMeta(meta);
        return result;
    }

    /** Перевести кассету на следующую песню (по кругу). Исходный предмет не меняется. */
    static ItemStack advance(ItemStack cassette) {
        List<String> list = tracks(cassette);
        if (list.isEmpty()) return cassette;
        return withIndex(cassette, list, nextIndex(index(cassette), list.size()));
    }

    /** Перевести кассету на предыдущую песню (шифт + ПКМ). Порядок строк не меняется. */
    static ItemStack previous(ItemStack cassette) {
        List<String> list = tracks(cassette);
        if (list.isEmpty()) return cassette;
        return withIndex(cassette, list, previousIndex(index(cassette), list.size()));
    }

    /** Тот же предмет с другим номером звучащей песни: список строк не переставляется. */
    private static ItemStack withIndex(ItemStack cassette, List<String> tracks, int index) {
        ItemStack result = cassette.clone();
        ItemMeta meta = result.getItemMeta();
        if (meta == null) return cassette;
        meta.getPersistentDataContainer().set(INDEX_KEY, PersistentDataType.INTEGER, index);
        decorate(meta, colorOf(cassette), tracks, index);
        result.setItemMeta(meta);
        return result;
    }

    /**
     * Название и описание: песни идут в порядке записи и местами не меняются;
     * переезжает только отметка — белая подчёркнутая строка с «▶».
     */
    private static void decorate(ItemMeta meta, DyeColor color, List<String> tracks, int index) {
        base(meta, color);
        List<Component> lore = new ArrayList<>();
        for (int i = 0; i < tracks.size(); i++) {
            Component title = DiscTracks.titleOfToken(tracks.get(i)).decoration(TextDecoration.ITALIC, false);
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

        // Любая чистая кассета — как ингредиент перекраски.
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
     * Плавка: любая кассета в печке превращается в обычный незерский кирпич
     * (предмет, не блок).
     *
     * <p>Записанная кассета — отдельный материал, поэтому одного рецепта по материалу
     * хватает на все записи. Чистые и окрашенные ловятся точными рецептами: у них
     * материал бумага, и рецепт «на бумагу» превращал бы в кирпич любую бумагу.
     */
    void registerSmelting() {
        ItemStack brick = new ItemStack(Material.NETHER_BRICK);

        NamespacedKey recordedKey = new NamespacedKey(plugin, "kasseta_smelt_recorded");
        if (Bukkit.getRecipe(recordedKey) != null) Bukkit.removeRecipe(recordedKey);
        Bukkit.addRecipe(new FurnaceRecipe(recordedKey, brick.clone(),
                new RecipeChoice.MaterialChoice(RECORDED_MATERIAL), 0.1F, 200));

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
}
