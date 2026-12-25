package com.yourserver.adaptation;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.SoundCategory;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class F8Command implements CommandExecutor, Listener, org.bukkit.command.TabCompleter {

    private static final String MAIN_TITLE = "§8F8";
    /** Кто сейчас качает трек: второй запрос от того же игрока ждём, а не дублируем. */
    private final java.util.Set<java.util.UUID> musicBusy =
            java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static final String ENCHANT_TITLE = "§8Новые чарки";
    private static final String BLOCK_TITLE = "§8Новые блоки";
    private static final String ITEM_TITLE = "§8Новые предметы";
    private static final String DRINK_TITLE = "§8Напитки";
    private static final String CASSETTE_TITLE = "§8Кассеты";
    private static final String ALL_TITLE = "§8Все предметы";
    /** Страница «все предметы»: текущая страница у каждого игрока. */
    private final Map<UUID, Integer> allPages = new HashMap<>();
    /** Слоты каталога на странице «все предметы» (внутренние, без рамки). */
    private static final int[] ALL_SLOTS = {
            10, 11, 12, 13, 14, 15, 16,
            19, 20, 21, 22, 23, 24, 25,
            28, 29, 30, 31, 32, 33, 34,
            37, 38, 39, 40, 41, 42, 43
    };
    /**
     * Предметы, которых нет в быстрых каталогах: книги чар (оба броска),
     * блоки смолы во всех стадиях, панель АПВШ, плакаты, полный кувшин.
     * Остальные подмешиваются из ITEM_CATALOG, напитков, кассет и косметики.
     */
    static final List<String> ALL_EXTRA = List.of(
            "adaptation_1", "adaptation_2", "adaptation_3", "d20", "d20_old", "rollback_totem",
            "copper_note_1", "copper_note_2", "copper_note_3", "copper_note_4",
            "resin_plain", "resin_sealed", "resin_loot", "resin_clump",
            "apvsh", "apvsh_pane", "jug_filled", "poster_1", "poster_2");
    /** Ключи, которые плагин просит у пака: их и проверяем по /f8 sound. */
    static final String[] TEST_SOUND_KEYS = {"f8resurs:pet-talking1", "f8resurs:pet-talking2"};

    private final AdaptationPlugin plugin;
    private final DiceRollListener diceRollListener;
    private final FlaskListener flaskListener;
    private final RollbackListener rollbackListener;
    private final CopperBlockListener copperBlockListener;
    private final CaviarListener caviarListener;
    private final WinterFishing winterFishing;
    private final AncientJug ancientJug;
    private final PetManager petManager;
    private final CrownPet crownPet;
    private final Apvsh apvsh;

    private final NamespacedKey menuKey;
    /** Тексты музыки из settings/music.yml (раздел messages). */
    private final MusicMessages messages;

    public F8Command(
            AdaptationPlugin plugin,
            DiceRollListener diceRollListener,
            FlaskListener flaskListener,
            RollbackListener rollbackListener,
            CopperBlockListener copperBlockListener,
            CaviarListener caviarListener,
            WinterFishing winterFishing,
            AncientJug ancientJug,
            PetManager petManager,
            CrownPet crownPet,
            Apvsh apvsh
    ) {
        this.plugin = plugin;
        this.diceRollListener = diceRollListener;
        this.flaskListener = flaskListener;
        this.rollbackListener = rollbackListener;
        this.copperBlockListener = copperBlockListener;
        this.caviarListener = caviarListener;
        this.winterFishing = winterFishing;
        this.ancientJug = ancientJug;
        this.petManager = petManager;
        this.crownPet = crownPet;
        this.apvsh = apvsh;
        this.menuKey = new NamespacedKey(plugin, "f8_menu");
        this.messages = new MusicMessages(plugin);
    }

    @Override
    public boolean onCommand(
            CommandSender sender,
            Command command,
            String label,
            String[] args
    ) {
        // /f8 reload — перечитать settings/*.yml (доступно и из консоли).
        if (args.length > 0 && args[0].equalsIgnoreCase("reload")) {
            if (!sender.hasPermission("f8.admin")) {
                sender.sendMessage("§cНедостаточно прав.");
                return true;
            }
            messages.reload();
            String summary = plugin.reloadPluginSettings();
            sender.sendMessage("§aНастройки f8-plugin перечитаны из settings/*.yml.");
            if (summary != null && !summary.isBlank()) sender.sendMessage(summary);
            return true;
        }

        // /f8 config — где что лежит: settings/, content/, data/.
        if (args.length > 0 && args[0].equalsIgnoreCase("config")) {
            if (!sender.hasPermission("f8.admin")) {
                sender.sendMessage("§cНедостаточно прав.");
                return true;
            }
            for (String line : Layout.describe(plugin)) sender.sendMessage(line);
            return true;
        }

        // /f8 rp — что плагин видит из RP Engine: посуда, API, модели рядом.
        if (args.length > 0 && args[0].equalsIgnoreCase("rp")) {
            if (!sender.hasPermission("f8.admin")) {
                sender.sendMessage("§cНедостаточно прав.");
                return true;
            }
            ShotGlass glass = plugin.shotGlass();
            if (glass == null) {
                sender.sendMessage("§cПосуда RP Engine не подключена.");
                return true;
            }
            Player viewer = sender instanceof Player player ? player : null;
            for (String line : glass.report(viewer)) sender.sendMessage(line);
            return true;
        }

        // /f8 sound — проиграть оба звука пака самому себе (диагностика пака).
        if (args.length > 0 && args[0].equalsIgnoreCase("sound")) {
            if (!sender.hasPermission("f8.admin")) {
                sender.sendMessage("§cНедостаточно прав.");
                return true;
            }
            if (!(sender instanceof Player player)) {
                sender.sendMessage("§cПроверка звука доступна только игроку.");
                return true;
            }
            playTestSounds(player);
            return true;
        }

        // /f8 pets kill — убрать активных и застрявших питомцев (доступно и из консоли).
        if (args.length >= 2 && args[0].equalsIgnoreCase("pets") && args[1].equalsIgnoreCase("kill")) {
            if (!sender.hasPermission("f8.admin")) {
                sender.sendMessage("§cНедостаточно прав.");
                return true;
            }
            int removed = petManager.killAll() + (crownPet != null ? crownPet.killAll() : 0);
            sender.sendMessage("§aОчистка завершена: удалено сущностей питомцев — §f" + removed + "§a.");
            return true;
        }

        // /f8 drinks — что плагин на самом деле прочитал из файлов напитков.
        if (args.length > 0 && (args[0].equalsIgnoreCase("drinks")
                || args[0].equalsIgnoreCase("напитки"))) {
            if (!sender.hasPermission("f8.admin")) {
                sender.sendMessage("§cНедостаточно прав.");
                return true;
            }
            for (String line : drinkReport()) sender.sendMessage(line);
            return true;
        }

        // /f8 drunk — шкала опьянения: своя или чужая (для админа).
        if (args.length > 0 && args[0].equalsIgnoreCase("drunk")) {
            return drunk(sender, args);
        }

        // /f8 music "<название>" "<ссылка>" — своя музыка на пластинку в руке.
        if (args.length > 0 && args[0].equalsIgnoreCase("music")) {
            return music(sender, args);
        }

        if (!(sender instanceof Player player)) {
            sender.sendMessage("§7Использование: /f8 reload — перечитать settings/*.yml, косметику и новые YAML-файлы");
            sender.sendMessage("§7             /f8 config — где что лежит и что не на месте");
            sender.sendMessage("§7             /f8 drinks — что прочитано из recipe-poilo.yml и napitki.yml");
            return true;
        }

        if (!player.hasPermission("f8.admin")) {
            return true;
        }

        if (args.length > 0 && args[0].equalsIgnoreCase("pet")) {
            // /f8 pet — первый тестовый питомец, /f8 pet 2 — живая корона.
            if (args.length > 1 && args[1].equals("2")) {
                if (crownPet == null) {
                    player.sendMessage("§cПитомец-корона недоступен.");
                    return true;
                }
                crownPet.toggle(player);
                return true;
            }
            if (args.length > 1 && !args[1].equals("1")) {
                player.sendMessage("§7Использование: §f/f8 pet [1|2]§7 — 1: тестовый питомец, 2: живая корона.");
                return true;
            }
            petManager.toggle(player);
            return true;
        }

        openMainMenu(player);
        return true;
    }

    private void openMainMenu(Player player) {
        Inventory inventory = Bukkit.createInventory(null, 54, MAIN_TITLE);
        fill(inventory);

        inventory.setItem(4, createMenuItem(
                Material.BOOK,
                "§6§lМеню плагина F8",
                List.of("§7Категории ниже. Броски без меню: /d20 give|enchant"),
                null));

        inventory.setItem(10, createMenuItem(
                Material.ENCHANTED_BOOK,
                "§bЧарки",
                List.of("§7Адаптация I–III", "§7Бросок I (новый) и Бросок old", "§7Тотем отката"),
                "enchants"));

        inventory.setItem(12, createMenuItem(
                Material.NOTE_BLOCK,
                "§6Блоки",
                List.of("§7Медный нотный блок, смола, АПВШ"),
                "blocks"));

        inventory.setItem(14, createMenuItem(
                Material.CHEST,
                "§bПредметы",
                List.of("§7Колбы, икра, кувшин, сигареты, шейкер…"),
                "items"));

        inventory.setItem(16, createMenuItem(
                Material.POTION,
                "§eНапитки",
                List.of("§7Все напитки плагина"),
                "drinks"));

        inventory.setItem(20, createMenuItem(
                Material.PAPER,
                "§dКассеты",
                List.of("§7Чистые кассеты — по одной на цвет"),
                "cassettes"));

        inventory.setItem(22, createMenuItem(
                Material.COMPASS,
                "§aВсе предметы плагина",
                List.of("§7Полный каталог с листалкой:", "§7чарки, блоки, напитки,", "§7кассеты, плакаты, косметика"),
                "all_items"));

        inventory.setItem(24, createMenuItem(
                Material.PAPER,
                "§fПлакаты",
                List.of("§7Переименованная бумага:", "§f«Не курить 1» и «Не курить 2»"),
                "posters"));

        player.openInventory(inventory);
    }

    private void openEnchantMenu(Player player) {
        Inventory inventory = Bukkit.createInventory(
                null,
                36,
                ENCHANT_TITLE
        );

        fill(inventory);

        inventory.setItem(
                10,
                createEnchantmentBook(
                        "Адаптация I",
                        "adaptation_1"
                )
        );

        inventory.setItem(
                12,
                createEnchantmentBook(
                        "Адаптация II",
                        "adaptation_2"
                )
        );

        inventory.setItem(
                14,
                createEnchantmentBook(
                        "Адаптация III",
                        "adaptation_3"
                )
        );

        inventory.setItem(
                16,
                createEnchantmentBook(
                        "Бросок I",
                        "d20",
                        "§7Новый: кубик крутится с крита, число — в титле"
                )
        );

        inventory.setItem(
                18,
                createEnchantmentBook(
                        "Бросок old",
                        "d20_old",
                        "§7Старый: прокрутка в боссбаре, как раньше"
                )
        );

        inventory.setItem(
                22,
                createTaggedItem(
                        rollbackListener.createRollbackTotem(),
                        "rollback_totem"
                )
        );

        inventory.setItem(
                31,
                createMenuItem(
                        Material.ARROW,
                        "§7Назад",
                        Collections.emptyList(),
                        "back"
                )
        );

        player.openInventory(inventory);
    }

    private void openBlockMenu(Player player) {
        Inventory inventory = Bukkit.createInventory(
                null,
                27,
                BLOCK_TITLE
        );

        fill(inventory);

        // Медный нотный блок — четыре ступени окисления, каждая своим предметом:
        // поставленная ступень сохраняется, дальше блок стареет сам.
        for (int stage = CopperNoteStages.FIRST; stage <= CopperNoteStages.LAST; stage++) {
            inventory.setItem(
                    9 + stage,
                    createMenuItem(
                            Material.NOTE_BLOCK,
                            "§f" + CopperNoteStages.itemName(stage),
                            List.of(),
                            "copper_note_" + stage
                    )
            );
        }

        inventory.setItem(14, createTaggedItem(plugin.resin.item(false), "resin_plain"));
        inventory.setItem(15, createTaggedItem(plugin.resin.item(true), "resin_sealed"));

        inventory.setItem(
                16,
                createMenuItem(
                        Material.NOTE_BLOCK,
                        "§fАПВШ",
                        List.of(),
                        "apvsh"
                )
        );

        inventory.setItem(
                22,
                createMenuItem(
                        Material.ARROW,
                        "§7Назад",
                        Collections.emptyList(),
                        "back"
                )
        );

        player.openInventory(inventory);
    }

    static final List<String> ITEM_CATALOG = List.of("water_flask", "poison_flask", "red_caviar", "black_caviar",
            "empty_cod", "empty_salmon", "caviar_sandwich_red", "caviar_sandwich_black",
            "icy_rime", "rime", "depleted_rime", "ice_caviar", "ice_caviar_sandwich", "ancient_jug",
            "crab_claw", "cigarette", "cigarette_lit", "cigarette_small", "cigarette_small_lit",
            "cigarette_regular", "cigarette_regular_lit",
            "shaker", "hot_water", "pirate_rum", "chisel");

    private ItemStack catalogItem(String id) {
        return switch (id) {
            case "chisel" -> plugin.resin.chisel();
            case "water_flask" -> flaskListener.createWaterFlask();
            case "poison_flask" -> flaskListener.createPoisonFlask();
            case "red_caviar" -> caviarListener.createRedCaviar();
            case "black_caviar" -> caviarListener.createBlackCaviar();
            case "empty_cod" -> caviarListener.createDepletedFish(Material.COD);
            case "empty_salmon" -> caviarListener.createDepletedFish(Material.SALMON);
            case "caviar_sandwich_red" -> caviarListener.createCaviarSandwich("red");
            case "caviar_sandwich_black" -> caviarListener.createCaviarSandwich("black");
            case "icy_rime" -> winterFishing.items.create(WinterItems.Kind.TOOL);
            case "rime" -> winterFishing.items.create(WinterItems.Kind.RAW);
            case "depleted_rime" -> winterFishing.items.create(WinterItems.Kind.DEPLETED);
            case "ice_caviar" -> winterFishing.items.create(WinterItems.Kind.ROE);
            case "ice_caviar_sandwich" -> winterFishing.items.create(WinterItems.Kind.SANDWICH);
            case "ancient_jug" -> ancientJug.createEmpty();
            case "crab_claw" -> winterFishing.items.create(WinterItems.Kind.CLAW);
            case "cigarette" -> Cigarette.cold();
            case "cigarette_lit" -> Cigarette.lit();
            case "cigarette_small" -> Cigarette.coldSmall();
            case "cigarette_small_lit" -> Cigarette.litSmall();
            case "cigarette_regular" -> Cigarette.coldRegular();
            case "cigarette_regular_lit" -> Cigarette.litRegular();
            case "shaker" -> Shaker.create();
            case "hot_water" -> Shaker.createHotWaterBottle();
            case "pirate_rum" -> BambooBarrel.createPirateRum();
            default -> throw new IllegalArgumentException("Неизвестный предмет каталога");
        };
    }

    /** Напитки из комплекта — они в меню всегда и в этом порядке. */
    static final List<String> DRINK_CATALOG = List.of(
            "drink_mead", "drink_matcha_tea", "drink_daiquiri", "drink_iced_latte", "drink_murk", "drink_pirate_rum");

    /**
     * Все напитки, которые можно получить из /f8 → предметы → напитки: сначала
     * привычный комплект, потом всё, что владелец дописал в
     * {@code settings/recipe-poilo.yml}. Новый напиток появляется в меню сам.
     */
    static List<String> drinkCatalog() {
        List<String> ids = new ArrayList<>(DRINK_CATALOG);
        for (DrinkRecipes.Drink drink : DrinkRecipes.current().list()) {
            String id = "drink_" + drink.id();
            if (!ids.contains(id)) ids.add(id);
        }
        return ids;
    }

    private ItemStack drinkItem(String id) {
        return switch (id) {
            case "drink_mead" -> Shaker.createDrinkItem(Shaker.RECIPE_MEAD);
            case "drink_matcha_tea" -> Shaker.createDrinkItem(Shaker.RECIPE_MATCHA_TEA);
            case "drink_daiquiri" -> Shaker.createDrinkItem(Shaker.RECIPE_DAIQUIRI);
            case "drink_iced_latte" -> Shaker.createDrinkItem(Shaker.RECIPE_ICED_LATTE);
            case "drink_murk" -> Shaker.createDrinkItem(Shaker.RECIPE_MURK);
            case "drink_pirate_rum" -> BambooBarrel.createPirateRum();
            default -> {
                // Напиток, добавленный в settings/recipe-poilo.yml: готовим по рецепту из файла.
                if (id.startsWith("drink_")) {
                    DrinkRecipes.Drink drink = DrinkRecipes.current().get(id.substring("drink_".length()));
                    if (drink != null) {
                        // Бочковый напиток выдаём бутылочкой из бочки: у неё годы, качество и глотки.
                        yield drink.shaker() ? Shaker.createDrinkItem(drink.id())
                                : BambooBarrel.createBarrelDrink(drink.id(), 0, 1, 3);
                    }
                }
                throw new IllegalArgumentException("Неизвестный напиток каталога");
            }
        };
    }

    /** Меню со всеми напитками: те же предметы, что игрок получает из шейкера и бочки. */
    private void openDrinkMenu(Player player) {
        Inventory inventory = Bukkit.createInventory(null, 54, DRINK_TITLE);
        fill(inventory);
        int[] slots = {19, 20, 21, 22, 23, 24, 25, 28, 29, 30, 31, 32, 33, 34, 37, 38, 39, 40, 41, 42, 43};
        List<String> drinks = drinkCatalog();
        for (int i = 0; i < drinks.size() && i < slots.length; i++) {
            String id = drinks.get(i);
            inventory.setItem(slots[i], createTaggedItem(drinkItem(id), id));
        }
        inventory.setItem(49, createMenuItem(Material.ARROW, "§7Назад", Collections.emptyList(), "back_items"));
        player.openInventory(inventory);
    }

    /** Вкладка предметов → кассеты: все чистые кассеты, включая окрашенные. */
    private void openCassetteMenu(Player player) {
        Inventory inventory = Bukkit.createInventory(null, 54, CASSETTE_TITLE);
        fill(inventory);

        List<ItemStack> cassettes = new ArrayList<>();
        cassettes.add(Cassette.create(null));
        for (org.bukkit.DyeColor color : org.bukkit.DyeColor.values()) {
            cassettes.add(Cassette.create(color));
        }

        int[] slots = {
                10, 11, 12, 13, 14, 15, 16,
                19, 20, 21, 22, 23, 24, 25,
                28, 29, 30
        };
        for (int i = 0; i < cassettes.size() && i < slots.length; i++) {
            inventory.setItem(slots[i], cassettes.get(i));
        }

        inventory.setItem(49, createMenuItem(Material.ARROW, "§7Назад",
                Collections.emptyList(), "back_items"));
        player.openInventory(inventory);
    }

    private void openItemMenu(Player player) {
        Inventory inventory = Bukkit.createInventory(null, 54, ITEM_TITLE);
        fill(inventory);
        int[] slots = {
                10, 11, 12, 13, 14, 15, 16,
                19, 20, 21, 22, 23, 24, 25,
                28, 29, 30, 31, 32, 33, 34,
                37, 38, 39, 40, 41, 42, 43
        };
        for (int i = 0; i < ITEM_CATALOG.size(); i++) {
            String id = ITEM_CATALOG.get(i);
            inventory.setItem(slots[i], createTaggedItem(catalogItem(id), id));
        }
        inventory.setItem(45, createMenuItem(
                Material.POTION,
                "§bНапитки",
                List.of("§7Все напитки плагина"),
                "drinks"
        ));
        inventory.setItem(47, createMenuItem(
                Material.PAPER,
                "§dКассеты",
                List.of("§7Все чистые кассеты — по одной на цвет"),
                "cassettes"
        ));
        inventory.setItem(49, createMenuItem(Material.ARROW, "§7Назад", Collections.emptyList(), "back"));
        player.openInventory(inventory);
    }

    /** Чистые кассеты для каталога: пустая + по одной на цвет красителя. */
    static List<String> cassetteCatalogIds() {
        List<String> ids = new ArrayList<>();
        ids.add("cassette");
        for (org.bukkit.DyeColor color : org.bukkit.DyeColor.values()) {
            ids.add("cassette_" + color.name().toLowerCase(java.util.Locale.ROOT));
        }
        return ids;
    }

    /** Ид косметики в общем каталоге — по одному на предмет каталога профиля. */
    private List<String> cosmeticIds() {
        List<String> ids = new ArrayList<>();
        var manager = plugin.profileManager();
        CosmeticCatalog catalog = manager == null ? null : manager.cosmeticCatalog();
        if (catalog != null) {
            for (CosmeticCatalog.Cosmetic cosmetic : catalog.list()) {
                ids.add("cosmetic:" + cosmetic.id());
            }
        }
        return ids;
    }

    /**
     * Полный каталог «всех предметов плагина»: чарки и блоки сверху, дальше
     * привычные предметы, напитки, кассеты и косметика. Порядок стабилен —
     * по нему считается страница в {@link #openAllItemsAt}.
     */
    static List<String> allItemIds(List<String> drinkIds, List<String> cosmetic) {
        List<String> ids = new ArrayList<>(ALL_EXTRA);
        for (String id : ITEM_CATALOG) if (!ids.contains(id)) ids.add(id);
        for (String id : drinkIds) if (!ids.contains(id)) ids.add(id);
        for (String id : cassetteCatalogIds()) if (!ids.contains(id)) ids.add(id);
        for (String id : cosmetic) if (!ids.contains(id)) ids.add(id);
        return ids;
    }

    /** Настоящий предмет по ид общего каталога (без меню-метки). */
    private ItemStack allItem(String id) {
        switch (id) {
            case "adaptation_1": return createAdaptationBook(1);
            case "adaptation_2": return createAdaptationBook(2);
            case "adaptation_3": return createAdaptationBook(3);
            case "d20": return createD20Book(DiceRules.Variant.NEW);
            case "d20_old": return createD20Book(DiceRules.Variant.OLD);
            case "rollback_totem": return rollbackListener.createRollbackTotem();
            case "copper_note_1": case "copper_note_2": case "copper_note_3": case "copper_note_4":
                return copperBlockListener.createCopperBlockItem(id.charAt(id.length() - 1) - '0', false);
            case "resin_plain": return plugin.resin.item(false);
            case "resin_sealed": return plugin.resin.item(true);
            case "resin_loot": return plugin.resin.revealedBlock();
            case "resin_clump": return new ItemStack(Material.RESIN_CLUMP);
            case "apvsh": return apvsh != null ? apvsh.createApvshBlockItem() : new ItemStack(Material.PAPER);
            case "apvsh_pane": return Apvsh.createPane();
            case "jug_filled": return ancientJug.create(5, AncientJug.WATER_KIND, null, null);
            case "poster_1": return poster("Не курить 1");
            case "poster_2": return poster("Не курить 2");
            case "cassette": return Cassette.create(null);
            default:
                if (ITEM_CATALOG.contains(id)) return catalogItem(id);
                if (id.startsWith("drink_")) return drinkItem(id);
                if (id.startsWith("cassette_")) {
                    String color = id.substring("cassette_".length()).toUpperCase(java.util.Locale.ROOT);
                    return Cassette.create(org.bukkit.DyeColor.valueOf(color));
                }
                if (id.startsWith("cosmetic:")) {
                    String wanted = id.substring("cosmetic:".length());
                    var manager = plugin.profileManager();
                    CosmeticCatalog catalog = manager == null ? null : manager.cosmeticCatalog();
                    if (catalog != null) {
                        for (CosmeticCatalog.Cosmetic cosmetic : catalog.list()) {
                            if (cosmetic.id().equals(wanted)) return Cosmetics.item(plugin, cosmetic);
                        }
                    }
                    return new ItemStack(Material.PAPER);
                }
                throw new IllegalArgumentException("Неизвестный предмет каталога: " + id);
        }
    }

    /** Плакат: переименованная бумага, модель подставляет PaintingListener. */
    private static ItemStack poster(String name) {
        ItemStack paper = new ItemStack(Material.PAPER);
        ItemMeta meta = paper.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(name);
            paper.setItemMeta(meta);
        }
        PaintingListener.updatePaintingModel(paper);
        return paper;
    }

    /** Страница «все предметы», где лежит предмет с этим ид. */
    private void openAllItemsAt(Player player, String id) {
        int index = allItemIds(drinkCatalog(), cosmeticIds()).indexOf(id);
        openAllItems(player, index >= 0 ? index / ALL_SLOTS.length : 0);
    }

    /** Общий каталог со всеми предметами плагина и листалкой внизу. */
    private void openAllItems(Player player, int page) {
        List<String> ids = allItemIds(drinkCatalog(), cosmeticIds());
        int pages = Math.max(1, (ids.size() + ALL_SLOTS.length - 1) / ALL_SLOTS.length);
        int current = Math.max(0, Math.min(page, pages - 1));
        allPages.put(player.getUniqueId(), current);

        Inventory inventory = Bukkit.createInventory(null, 54, ALL_TITLE);
        fill(inventory);
        inventory.setItem(4, createMenuItem(
                Material.PAPER,
                "§fСтраница " + (current + 1) + " из " + pages,
                List.of("§7Всего предметов плагина: " + ids.size()),
                null));

        int from = current * ALL_SLOTS.length;
        for (int i = 0; i < ALL_SLOTS.length && from + i < ids.size(); i++) {
            String id = ids.get(from + i);
            ItemStack shown;
            try {
                shown = allItem(id);
            } catch (RuntimeException error) {
                shown = new ItemStack(Material.BARRIER);
            }
            inventory.setItem(ALL_SLOTS[i], createTaggedItem(shown, "all:" + id));
        }

        if (current > 0) {
            inventory.setItem(45, createMenuItem(
                    Material.ARROW, "§7Назад", Collections.emptyList(), "all_prev"));
        }
        inventory.setItem(49, createMenuItem(
                Material.ARROW, "§7В меню", Collections.emptyList(), "back"));
        if (current < pages - 1) {
            inventory.setItem(53, createMenuItem(
                    Material.ARROW, "§7Вперёд", Collections.emptyList(), "all_next"));
        }
        player.openInventory(inventory);
    }

    private ItemStack createEnchantmentBook(
            String enchantment,
            String id
    ) {
        return createEnchantmentBook(enchantment, id, null);
    }

    private ItemStack createEnchantmentBook(
            String enchantment,
            String id,
            String hint
    ) {
        ItemStack book = new ItemStack(Material.ENCHANTED_BOOK);

        ItemMeta meta = book.getItemMeta();

        if (meta == null) {
            return book;
        }

        meta.setDisplayName("§bЧародейская книга");
        meta.setLore(hint == null
                ? Collections.singletonList("§d" + enchantment)
                : List.of("§d" + enchantment, hint));
        meta.setEnchantmentGlintOverride(true);

        meta.getPersistentDataContainer().set(
                menuKey,
                PersistentDataType.STRING,
                id
        );

        book.setItemMeta(meta);

        return book;
    }

    private ItemStack createTaggedItem(
            ItemStack item,
            String id
    ) {
        ItemStack result = item.clone();

        ItemMeta meta = result.getItemMeta();

        if (meta != null) {
            meta.getPersistentDataContainer().set(
                    menuKey,
                    PersistentDataType.STRING,
                    id
            );

            result.setItemMeta(meta);
        }

        return result;
    }

    private ItemStack createMenuItem(
            Material material,
            String name,
            List<String> lore,
            String id
    ) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();

        if (meta == null) {
            return item;
        }

        meta.setDisplayName(name);

        if (lore != null && !lore.isEmpty()) {
            meta.setLore(new ArrayList<>(lore));
        }

        if (id != null) {
            meta.getPersistentDataContainer().set(
                    menuKey,
                    PersistentDataType.STRING,
                    id
            );
        }

        item.setItemMeta(meta);

        return item;
    }

    private String getId(ItemStack item) {
        if (item == null || !item.hasItemMeta()) {
            return null;
        }

        ItemMeta meta = item.getItemMeta();

        if (meta == null) {
            return null;
        }

        return meta.getPersistentDataContainer().get(
                menuKey,
                PersistentDataType.STRING
        );
    }

    private void fill(Inventory inventory) {
        ItemStack inner = fillerPane(Material.GRAY_STAINED_GLASS_PANE);
        ItemStack border = fillerPane(Material.BLACK_STAINED_GLASS_PANE);

        int size = inventory.getSize();
        int cols = 9;
        int rows = size / cols;

        for (int i = 0; i < size; i++) {
            int row = i / cols;
            int col = i % cols;
            boolean isBorder = row == 0 || row == rows - 1 || col == 0 || col == cols - 1;
            inventory.setItem(i, isBorder ? border : inner);
        }
    }

    /** Фоновая стеклянная панель (рамка/заполнитель) без видимого имени. */
    private ItemStack fillerPane(Material material) {
        ItemStack pane = new ItemStack(material);
        ItemMeta meta = pane.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(" ");
            pane.setItemMeta(meta);
        }
        return pane;
    }

    /**
     * Играет оба ключа пака прямо в ушах игрока, без питомцев и без условий.
     * Если тут тишина — виноват пак, а не логика питомцев.
     */
    void playTestSounds(Player player) {
        for (int i = 0; i < TEST_SOUND_KEYS.length; i++) {
            final String key = TEST_SOUND_KEYS[i];
            final long delay = i * 40L;
            plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                if (!player.isOnline()) return;
                player.playSound(player.getLocation(), key, SoundCategory.MASTER, 1.0f, 1.0f);
                plugin.getLogger().info("Проверка звука: отправлен " + key
                        + " игроку " + player.getName());
            }, delay);
        }
        player.sendMessage("§7Проверка звуков пака: сейчас §f" + TEST_SOUND_KEYS[0]
                + "§7, через 2 секунды §f" + TEST_SOUND_KEYS[1] + "§7.");
        player.sendMessage("§7Тишина? Смотрите клиентский §flogs/latest.log§7: "
                + "§fUnable to play unknown soundEvent§7 — нет ключа в sounds.json; "
                + "§fis stereo§7 — ogg должен быть моно.");
    }

    // ===== /f8 drinks: что реально прочитано =====

    /**
     * Подробный отчёт по напиткам: откуда читаются файлы, какие напитки загрузились,
     * что каждый просит в бочку, сколько варится и когда какое качество. Нужен, когда
     * «добавил рецепт — а он не работает»: тут видно и ошибку файла, и забытый id,
     * и рецепт, который пишет ингредиенты не в том виде.
     */
    List<String> drinkReport() {
        List<String> lines = new ArrayList<>();
        DrinkRecipes recipes = DrinkRecipes.current();
        BarrelDrinks barrel = BarrelDrinks.current();

        lines.add("§8==== §6Напитки §8====");
        Path recipePath = Layout.settings(plugin, "recipe-poilo.yml");
        Path barrelPath = Layout.data(plugin, BarrelDrinks.FILE);
        lines.add("§7Рецепты: §f" + recipePath + (Files.exists(recipePath) ? "" : " §c(файла нет)"));
        lines.add("§7Выдержка: §f" + barrelPath + (Files.exists(barrelPath) ? "" : " §c(файла нет)"));
        lines.add("§7Загружено: §f" + recipes.size() + " §7(шейкер: §f" + recipes.shakerDrinks().size()
                + "§7, бочка: §f" + recipes.barrelDrinks().size() + "§7), профилей в napitki: §f"
                + barrel.ids().size());

        StringBuilder allowed = new StringBuilder();
        for (DrinkRecipes.BarrelIngredient ingredient : DrinkRecipes.BarrelIngredient.values()) {
            if (allowed.length() > 0) allowed.append(", ");
            allowed.append(ingredient.label());
        }
        lines.add("§7Id в recipe-poilo.yml: §f" + String.join(", ", recipes.ids()));
        lines.add("§7Id в napitki.yml: §f" + String.join(", ", barrel.ids()));
        lines.add("§7Свои предметы бочки: §f" + allowed);
        lines.add("§7Плюс любые предметы, названные в рецептах (по имени материала: brown_mushroom).");
        lines.add("§7Бочковому напитку нужен свой блок в napitki.yml — без него он не создаётся.");

        if (plugin.lastDrinkError() != null) {
            lines.add("§cОшибка recipe-poilo.yml: §f" + plugin.lastDrinkError());
            lines.add("§cПока файл с ошибкой, работают СТАРЫЕ напитки — новых в списке не будет.");
        }
        if (plugin.lastBarrelError() != null) {
            lines.add("§cОшибка napitki.yml: §f" + plugin.lastBarrelError());
        }
        if (!recipes.problems().isEmpty()) {
            lines.add("§8— пропущено при чтении —");
            for (String problem : recipes.problems()) lines.add("§c" + problem);
        }

        lines.add("§8— бочковые —");
        for (DrinkRecipes.Drink drink : recipes.barrelDrinks()) {
            String id = drink.id();
            String text = recipes.recipeText(id);
            BarrelDrinks.Profile profile = barrel.of(id);
            StringBuilder line = new StringBuilder("§e" + id + " §f" + drink.name());
            if (text.isEmpty()) {
                line.append(" §c— рецепта нет!");
            } else {
                line.append(" §8· §f").append(text);
                line.append(" §8· варка ")
                        .append(String.format(java.util.Locale.ROOT, "%.1f", profile.brewTicks() / 20.0))
                        .append(" с");
                line.append(" §8· ").append(profile.bottles()).append(" бут.");
                line.append(" §8· год ").append(profile.ticksPerYear()).append(" тиков");
                line.append(" §8· годы ").append(yearsText(profile));
                line.append(" §8· за глоток ").append(drunkText(profile));
                if (drink.alcohol() > 0) line.append(" §8· alcohol: §f").append(drink.alcohol());
            }
            lines.add(line.toString());
            if (text.isEmpty()) {
                lines.add("  §c  почему: у напитка method: barrel, но ingredients пустые "
                        + "или записаны списком. Бочка читает только «предмет: сколько».");
            } else if (barrel.ownKeys(id).isEmpty()) {
                lines.add("  §e  своих настроек в napitki.yml нет: сроки и качества — из default "
                        + "(а там годы рома, 10 лет до безупречного и ромовая крепость).");
            } else if (!barrel.ownKeys(id).contains("drunk")) {
                lines.add("  §e  в napitki.yml нет drunk: крепость взята из default — как у рома.");
            }
        }

        lines.add("§8— шейкер —");
        for (DrinkRecipes.Drink drink : recipes.shakerDrinks()) {
            StringBuilder line = new StringBuilder("§e" + drink.id() + " §f" + drink.name());
            String text = recipes.shakerText(drink.id());
            if (!text.isEmpty()) line.append(" §8· §f").append(text);
            if (!drink.baseDrinks().isEmpty()) {
                line.append(" §8· §fнапитки: ").append(String.join(" + ", drink.baseDrinks()));
            }
            line.append(" §8· alcohol: §f").append(drink.alcohol());
            lines.add(line.toString());
        }

        List<String> notes = new ArrayList<>();
        for (String id : barrel.ids()) {
            if (recipes.get(id) == null) {
                String similar = similarIds(recipes, id);
                notes.add("§cпрофиль «" + id + "» в napitki.yml ни к чему не относится: "
                        + "в recipe-poilo.yml нет напитка с таким id (сверьте со списком id выше) — "
                        + "значит и напитка в игре нет" + (similar.isEmpty() ? "" : ". Похожие id: " + similar));
            }
        }
        // Медали за напитки: что прочитано из settings/medals.yml и почему медаль молчит.
        ProfileManager profiles = plugin.profileManager();
        if (profiles != null) {
            MedalSettings medals = profiles.medalSettings();
            lines.add("§8— медали за напитки (§fsettings/medals.yml§8) —");
            if (medals.drinkMedals().isEmpty()) {
                lines.add("§7раздела napitki: (или drinks:) нет — медали за напитки не выдаются");
            }
            for (MedalSettings.DrinkSpec spec : medals.drinkMedals().values()) {
                StringBuilder line = new StringBuilder("§e" + spec.source().replace("drink_medal_", ""))
                        .append(" §8· §fwhen: ").append(spec.trigger());
                if ("drink-made".equals(spec.trigger())) {
                    line.append(" §8· напиток: §f").append(spec.drink())
                            .append(spec.alcoholOnly() ? " §8(нужен алкоголь)" : " §8(любой)");
                }
                if (!spec.filled()) line.append(" §c— выключена: пустые title/reasons");
                lines.add(line.toString());
            }
            for (String problem : medals.problems()) lines.add("§c" + problem);
            lines.add("§7Сделал напиток — шейкер сразу, бочка при наборе бутылочки (качество у бутылочки).");
        }

        if (recipes.barrelDrinks().isEmpty()) {
            notes.add("§cбочковых напитков нет вообще: в recipe-poilo.yml ни у кого нет method: barrel");
        }
        if (!notes.isEmpty()) {
            lines.add("§8— замечания —");
            lines.addAll(notes);
        }
        lines.add("§8Годы пишутся как «до какого года»: 1, 2, 5, '*' (и дальше). "
                + "Ступени — tier из раздела quality.");
        return lines;
    }

    /** Похожие id — когда в одном файле опечатка в имени напитка. */
    private static String similarIds(DrinkRecipes recipes, String id) {
        List<String> similar = new ArrayList<>();
        String needle = DrinkRecipes.normalizeId(id);
        for (String drinkId : recipes.ids()) {
            String other = DrinkRecipes.normalizeId(drinkId);
            if (other.equals(needle) || other.contains(needle) || needle.contains(other)) similar.add(drinkId);
        }
        return String.join(", ", similar);
    }

    /** «1→1, 2→2, 5→5, 7→3, 8+→2». */
    private static String yearsText(BarrelDrinks.Profile profile) {
        StringBuilder text = new StringBuilder();
        for (BarrelDrinks.Years entry : profile.years()) {
            if (text.length() > 0) text.append(", ");
            text.append(entry.upToYears() < 0 ? "старше" : String.valueOf(entry.upToYears()))
                    .append("→").append(entry.tier());
        }
        return text.length() == 0 ? "нет" : text.toString();
    }

    /** «1→1, 2→1, 3→2, 4→2, 5→3» — единицы за глоток по ступеням. */
    private static String drunkText(BarrelDrinks.Profile profile) {
        StringBuilder text = new StringBuilder();
        for (Map.Entry<Integer, Integer> entry : new java.util.TreeMap<>(profile.drunk()).entrySet()) {
            if (text.length() > 0) text.append(", ");
            text.append(entry.getKey()).append("→").append(entry.getValue());
        }
        return text.length() == 0 ? "не пьянит" : text.toString();
    }

    private void giveItem(Player player, ItemStack item) {
        if (item == null) {
            return;
        }

        var leftovers = player.getInventory().addItem(item);

        for (ItemStack leftover : leftovers.values()) {
            player.getWorld().dropItemNaturally(
                    player.getLocation(),
                    leftover
            );
        }
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        String title = event.getView().getTitle();

        if (!title.equals(MAIN_TITLE)
                && !title.equals(ENCHANT_TITLE)
                && !title.equals(BLOCK_TITLE)
                && !title.equals(ITEM_TITLE)
                && !title.equals(DRINK_TITLE)
                && !title.equals(CASSETTE_TITLE)
                && !title.equals(ALL_TITLE)) {
            return;
        }

        event.setCancelled(true);

        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }

        if (event.getRawSlot() < 0
                || event.getRawSlot() >= event.getView().getTopInventory().getSize()) {
            return;
        }

        ItemStack clicked = event.getCurrentItem();

        // Кассеты выдаются как есть — это настоящие предметы, а не кнопки меню.
        if (title.equals(CASSETTE_TITLE)) {
            if (!player.hasPermission("f8.admin")) return;
            if (clicked != null && Cassette.is(clicked)) {
                Inventory source = event.getView().getTopInventory();
                ItemStack cassette = clicked.clone();
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (player.isOnline() && player.hasPermission("f8.admin")
                            && player.getOpenInventory().getTopInventory() == source) {
                        giveItem(player, cassette);
                        player.closeInventory();
                    }
                });
                return;
            }
            if ("back_items".equals(getId(clicked))) {
                openItemMenu(player);
            }
            return;
        }

        if (title.equals(ALL_TITLE)) {
            if (!player.hasPermission("f8.admin")) return;
            String aid = getId(clicked);
            if (aid == null) return;
            UUID uuid = player.getUniqueId();
            if ("all_prev".equals(aid)) {
                openAllItems(player, allPages.getOrDefault(uuid, 0) - 1);
                return;
            }
            if ("all_next".equals(aid)) {
                openAllItems(player, allPages.getOrDefault(uuid, 0) + 1);
                return;
            }
            if ("back".equals(aid)) {
                openMainMenu(player);
                return;
            }
            if (aid.startsWith("all:")) {
                String itemId = aid.substring(4);
                Inventory source = event.getView().getTopInventory();
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (player.isOnline() && player.hasPermission("f8.admin")
                            && player.getOpenInventory().getTopInventory() == source) {
                        try {
                            giveItem(player, allItem(itemId)); // Настоящий предмет, без метки кнопки меню.
                        } catch (RuntimeException error) {
                            player.sendMessage("§cНе удалось выдать предмет.");
                        }
                        player.closeInventory();
                    }
                });
            }
            return;
        }

        String id = getId(clicked);

        if (id == null) {
            return;
        }

        if (!player.hasPermission("f8.admin")) return;
        if (title.equals(DRINK_TITLE) && drinkCatalog().contains(id)) {
            Inventory source = event.getView().getTopInventory();
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (player.isOnline() && player.hasPermission("f8.admin") && player.getOpenInventory().getTopInventory() == source) {
                    giveItem(player, drinkItem(id)); // Настоящий напиток с PDC, иначе меню-метка ломает шейкер.
                    player.closeInventory();
                }
            });
            return;
        }

        boolean resin = title.equals(BLOCK_TITLE) && ("resin_plain".equals(id) || "resin_sealed".equals(id));
        if (resin || (title.equals(ITEM_TITLE) && ITEM_CATALOG.contains(id))) {
            Inventory source = event.getView().getTopInventory();
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (player.isOnline() && player.hasPermission("f8.admin") && player.getOpenInventory().getTopInventory() == source) {
                    giveItem(player, resin ? plugin.resin.item("resin_sealed".equals(id)) : catalogItem(id)); // Настоящий предмет с игровыми PDC/едой, без метки кнопки меню.
                    player.closeInventory();
                }
            });
            return;
        }

        switch (id) {
            case "enchants" -> openEnchantMenu(player);

            case "blocks" -> openBlockMenu(player);

            case "items" -> openItemMenu(player);

            case "drinks" -> openDrinkMenu(player);

            case "all_items" -> openAllItems(player, 0);

            case "posters" -> openAllItemsAt(player, "poster_1");

            case "cassettes" -> openCassetteMenu(player);

            case "back_items" -> openItemMenu(player);

            case "back" -> openMainMenu(player);

            case "adaptation_1" -> {
                giveItem(
                        player,
                        createAdaptationBook(1)
                );
                player.closeInventory();
            }

            case "adaptation_2" -> {
                giveItem(
                        player,
                        createAdaptationBook(2)
                );
                player.closeInventory();
            }

            case "adaptation_3" -> {
                giveItem(
                        player,
                        createAdaptationBook(3)
                );
                player.closeInventory();
            }

            case "d20" -> {
                giveItem(
                        player,
                        createD20Book(DiceRules.Variant.NEW)
                );
                player.closeInventory();
            }

            case "d20_old" -> {
                giveItem(
                        player,
                        createD20Book(DiceRules.Variant.OLD)
                );
                player.closeInventory();
            }

            case "rollback_totem" -> {
                giveItem(
                        player,
                        rollbackListener.createRollbackTotem()
                );
                player.closeInventory();
            }

            case "water_flask" -> {
                giveItem(
                        player,
                        flaskListener.createWaterFlask()
                );
                player.closeInventory();
            }

            case "poison_flask" -> {
                giveItem(
                        player,
                        flaskListener.createPoisonFlask()
                );
                player.closeInventory();
            }

            case "copper_note_1", "copper_note_2", "copper_note_3", "copper_note_4" -> {
                // Ступень — в предмете: поставленный блок сразу нужной ступени.
                giveItem(
                        player,
                        copperBlockListener.createCopperBlockItem(
                                id.charAt(id.length() - 1) - '0', false)
                );
                player.closeInventory();
            }

            case "copper_note_block" -> {
                giveItem(
                        player,
                        createCopperBlock()
                );
                player.closeInventory();
            }

            case "apvsh" -> {
                if (apvsh != null) {
                    giveItem(
                            player,
                            apvsh.createApvshBlockItem()
                    );
                }
                player.closeInventory();
            }
        }
    }

    @EventHandler
    public void onInventoryDrag(InventoryDragEvent event) {
        String title = event.getView().getTitle();

        if (title.equals(MAIN_TITLE)
                || title.equals(ENCHANT_TITLE)
                || title.equals(BLOCK_TITLE)
                || title.equals(ITEM_TITLE)
                || title.equals(DRINK_TITLE)
                || title.equals(CASSETTE_TITLE)
                || title.equals(ALL_TITLE)) {
            event.setCancelled(true);
        }
    }

    private ItemStack createAdaptationBook(int level) {
        ItemStack book = new ItemStack(
                Material.ENCHANTED_BOOK
        );

        ItemMeta meta = book.getItemMeta();

        if (meta == null) {
            return book;
        }

        String roman = switch (level) {
            case 1 -> "I";
            case 2 -> "II";
            default -> "III";
        };

        meta.setDisplayName("§bЧародейская книга");

        meta.setLore(
                Collections.singletonList(
                        "§dАдаптация " + roman
                )
        );

        meta.setEnchantmentGlintOverride(true);

        book.setItemMeta(meta);

        return book;
    }

    private ItemStack createD20Book() {
        return createD20Book(DiceRules.Variant.NEW);
    }

    /** Книга броска: лор «Бросок I» — новый вид, «Бросок old» — старый. */
    private ItemStack createD20Book(DiceRules.Variant variant) {
        ItemStack book = new ItemStack(
                Material.ENCHANTED_BOOK
        );

        ItemMeta meta = book.getItemMeta();

        if (meta == null) {
            return book;
        }

        meta.setDisplayName("§bЧародейская книга");
        meta.setLore(Collections.singletonList(DiceRollListener.loreLine(variant)));
        meta.setEnchantmentGlintOverride(true);

        book.setItemMeta(meta);

        return book;
    }

    private ItemStack createCopperBlock() {
        return copperBlockListener.createCopperBlockItem();
    }

    // ===== ОПЬЯНЕНИЕ =====

    /**
     * {@code /f8 drunk minigame <клеток> <секунд>} — тестовое поле «встать» для админа:
     * раунд запускается сразу, игрок не ложится и ничем не ограничен.
     * {@code /f8 drunk minigame [ник] <клеток> <секунд>} — то же другому игроку,
     * {@code /f8 drunk minigame stop [ник]} — закрыть поле.
     */
    private boolean minigame(CommandSender sender, DrunkManager manager, String[] args) {
        if (!sender.hasPermission("f8.admin")) {
            sender.sendMessage("§cНедостаточно прав.");
            return true;
        }
        if (args.length >= 3 && args[2].equalsIgnoreCase("stop")) {
            Player target = args.length >= 4 ? Bukkit.getPlayerExact(args[3])
                    : sender instanceof Player self ? self : null;
            if (target == null) {
                sender.sendMessage("§cКого останавливать? /f8 drunk minigame stop <ник>");
                return true;
            }
            manager.stopMinigame(target);
            sender.sendMessage("§7Поле «встать» у §f" + target.getName() + "§7 закрыто.");
            return true;
        }
        if (args.length < 4) {
            sender.sendMessage("§7Настройки падений: зона §f" + manager.minigameZone() + " §7клеток, держать §f"
                    + (manager.minigameSeconds() == 0 ? "как у стадии" : manager.minigameSeconds() + " с"));
            sender.sendMessage("§7Запуск: /f8 drunk minigame [ник] <клеток 2..25> <секунд 0..300>, стоп: /f8 drunk minigame stop");
            return true;
        }
        boolean named = args.length >= 5;
        Player target;
        if (named) {
            target = Bukkit.getPlayerExact(args[2]);
            if (target == null) {
                sender.sendMessage("§cИгрок " + args[2] + " не в сети.");
                return true;
            }
        } else if (sender instanceof Player self) {
            target = self;
        } else {
            sender.sendMessage("§cИз консоли нужен ник: /f8 drunk minigame <ник> <клеток> <секунд>");
            return true;
        }
        int zone, seconds;
        try {
            zone = Integer.parseInt(args[named ? 3 : 2]);
            seconds = Integer.parseInt(args[named ? 4 : 3]);
        } catch (NumberFormatException error) {
            sender.sendMessage("§cНужны два числа: клетки и секунды.");
            return true;
        }
        if (zone < 2 || zone > 25 || seconds < 0 || seconds > 300) {
            sender.sendMessage("§cКлеток — от 2 до 25, секунд — от 0 до 300.");
            return true;
        }
        manager.startMinigame(target, zone, seconds);
        sender.sendMessage("§aТестовое поле запущено для §f" + target.getName() + "§a: зона §f" + zone
                + " §aклеток, держать §f" + (seconds == 0 ? "как у худшей стадии" : seconds + " с"));
        sender.sendMessage("§7Shift начинается попытку, A и D качают ползунок. Игрок не ложится, настройки не меняются.");
        return true;
    }

    /**
     * {@code /f8 drunk} — своё состояние; {@code /f8 drunk <ник>} — чужое;
     * {@code /f8 drunk <ник|me> <число|clear>} — выставить (только админ).
     */
    private boolean drunk(CommandSender sender, String[] args) {
        DrunkManager manager = DrunkManager.current();
        if (manager == null) {
            sender.sendMessage("§cОпьянение ещё не загружено.");
            return true;
        }

        if (args.length >= 2 && args[1].equalsIgnoreCase("minigame")) {
            return minigame(sender, manager, args);
        }

        if (args.length == 1) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage("§7Использование: /f8 drunk <ник> <число|clear>");
                return true;
            }
            showDrunk(sender, manager, player);
            return true;
        }

        if (!sender.hasPermission("f8.admin")) {
            sender.sendMessage("§cНедостаточно прав.");
            return true;
        }

        // /f8 drunk <ник> — посмотреть чужую шкалу
        if (args.length == 2) {
            Player target = Bukkit.getPlayerExact(args[1]);
            if (target == null) {
                if (sender instanceof Player self && isNumberOrClear(args[1])) {
                    applyDrunk(sender, manager, self, args[1]);
                    return true;
                }
                sender.sendMessage("§cИгрок " + args[1] + " не в сети.");
                return true;
            }
            showDrunk(sender, manager, target);
            return true;
        }

        Player target = "me".equalsIgnoreCase(args[1]) || "я".equalsIgnoreCase(args[1])
                ? (sender instanceof Player self ? self : null)
                : Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            sender.sendMessage("§cИгрок " + args[1] + " не в сети.");
            return true;
        }
        applyDrunk(sender, manager, target, args[2]);
        return true;
    }

    private void showDrunk(CommandSender sender, DrunkManager manager, Player target) {
        int points = manager.points(target.getUniqueId());
        DrunkStage stage = DrunkStage.of(points, manager.scale());
        int hangover = manager.hangoverTicks(target.getUniqueId()) / 20;
        sender.sendMessage("§6Опьянение " + target.getName() + "§7: §f" + points + "/" + manager.scale()
                + " §7— §f" + stage.title() + (hangover > 0 ? " §8(похмелье " + hangover + " c)" : ""));
    }

    private void applyDrunk(CommandSender sender, DrunkManager manager, Player target, String raw) {
        if (raw.equalsIgnoreCase("clear") || raw.equalsIgnoreCase("трезв")) {
            manager.clear(target);
            sender.sendMessage("§a" + target.getName() + " протрезвел.");
            return;
        }
        try {
            int value = Integer.parseInt(raw);
            manager.set(target, value);
            sender.sendMessage("§aОпьянение " + target.getName() + ": "
                    + manager.points(target.getUniqueId()) + "/" + manager.scale());
        } catch (NumberFormatException ex) {
            sender.sendMessage("§cНужно число, clear или ник игрока.");
        }
    }

    // ===== СВОЯ МУЗЫКА =====

    /** Подсказки к /f8: подкоманды и что писать дальше — вместо «вслепую». */
    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length <= 1) {
            return suggest(SUBCOMMANDS, args.length == 0 ? "" : args[0]);
        }

        String head = args[0].toLowerCase(java.util.Locale.ROOT);
        if (head.equals("music")) {
            if (args.length == 2) {
                List<String> options = new ArrayList<>();
                options.add("list");
                options.add("help");
                options.addAll(catalogTitles());
                return suggest(options, args[1]);
            }
            if (args.length == 3) {
                List<String> options = new ArrayList<>();
                options.add("\"<ссылка>\"");
                return suggest(options, args[2]);
            }
            return List.of();
        }
        if (head.equals("pet")) {
            return suggest(List.of("1", "2"), args[1]);
        }
        if (head.equals("drunk")) {
            if (args.length == 2) return suggest(List.of("<ник>", "me", "clear", "minigame"), args[1]);
            if (args[1].equalsIgnoreCase("minigame")) {
                return switch (args.length) {
                    case 3 -> List.of("stop", "5");
                    case 4 -> List.of("10");
                    case 5 -> List.of("3");
                    default -> List.of();
                };
            }
            return List.of();
        }
        if (head.equals("pets") && args.length == 2) {
            return suggest(List.of("kill"), args[1]);
        }
        return List.of();
    }

    /** Оставить только то, что начинается с уже набранного. */
    /** Названия треков каталога в кавычках — для подсказок. */
    private List<String> catalogTitles() {
        List<String> titles = new ArrayList<>();
        MusicSongs songs = plugin.musicSongs();
        if (songs == null) return titles;
        for (MusicSongs.Song song : songs.list()) titles.add("\"" + song.title() + "\"");
        return titles;
    }

    private static List<String> suggest(List<String> options, String prefix) {
        String head = prefix == null ? "" : prefix.toLowerCase(java.util.Locale.ROOT);
        List<String> result = new ArrayList<>();
        for (String option : options) {
            if (option.toLowerCase(java.util.Locale.ROOT).startsWith(head)) result.add(option);
        }
        return result;
    }

    /** Что вообще умеет /f8 — для подсказок и для /f8 без аргументов. */
    /**
     * Подкоманды /f8. Предметы выдаются только через меню, поэтому отдельных
     * команд вида /f8 hot_water больше нет.
     */
    private static final List<String> SUBCOMMANDS = List.of(
            "reload", "config", "rp", "sound", "music", "drinks", "drunk", "pet", "pets");

    /**
     * /f8 music — своя музыка на пластинках.
     *
     * <ul>
     *   <li>{@code /f8 music "название" "ссылка"} — скачать и записать пластинку в руке;</li>
     *   <li>{@code /f8 music list} — каталог, клик по названию берёт трек на пластинку;</li>
     *   <li>{@code /f8 music help} — то же самое одной строкой.</li>
     * </ul>
     */
    private boolean music(CommandSender sender, String[] args) {
        MusicSongs songs = plugin.musicSongs();
        MusicPack pack = plugin.musicPack();
        if (songs == null || pack == null) {
            sender.sendMessage(messages.text("error", "error", "settings/music.yml не прочитан"));
            return true;
        }

        String rest = args.length > 1 ? String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length)) : "";
        List<String> parts = splitArguments(rest);
        String head = parts.isEmpty() ? "" : parts.get(0);

        if (head.isEmpty() || head.equalsIgnoreCase("help")) {
            sendMusicHelp(sender);
            return true;
        }
        if (head.equalsIgnoreCase("list")) {
            printMusicList(sender, songs);
            return true;
        }

        if (!sender.hasPermission("f8.music")) {
            sender.sendMessage(messages.text("no-permission"));
            return true;
        }
        if (!(sender instanceof Player player)) {
            sender.sendMessage(messages.text("only-player"));
            return true;
        }

        // Одно название — взять готовый трек из каталога, ничего не качаем.
        if (parts.size() < 2) {
            MusicSongs.Song existing = songs.byTitle(head);
            if (existing == null) {
                sender.sendMessage(messages.text("unknown", "name", head));
                return true;
            }
            return applyTrack(player, existing);
        }

        String url = parts.get(1);
        if (!MusicImporter.isLink(url) && MusicImporter.localFile(pack, url) == null) {
            sender.sendMessage(messages.text("no-source"));
            return true;
        }

        ItemStack hand = player.getInventory().getItemInMainHand();
        if (!CustomDisc.is(hand) && DiscTracks.songKey(hand) == null) {
            sender.sendMessage(messages.text("need-disc"));
            return true;
        }

        // Такой трек уже есть — второй раз не качаем.
        MusicSongs.Song same = songs.byTitle(head);
        if (same != null) return applyTrack(player, same);

        if (songs.size() >= pack.maxTracks()) {
            player.sendMessage(messages.text("full"));
            return true;
        }
        if (!musicBusy.add(player.getUniqueId())) {
            player.sendMessage(messages.text("busy"));
            return true;
        }

        // Ресурспак нужен только когда музыка идёт через пак. Через Plasmo Voice
        // папка пака вообще не участвует, поэтому её и не требуем.
        VoiceMusic voice = plugin.voiceMusic();
        if ((voice == null || !voice.enabled()) && !pack.available()) {
            musicBusy.remove(player.getUniqueId());
            sender.sendMessage(messages.text("no-pack"));
            return true;
        }

        player.sendMessage(messages.text("downloading", "name", head));
        Path workDir = plugin.getDataFolder().toPath().resolve("music").resolve("tmp");
        MusicImporter.fetchAsync(pack, url, workDir).whenComplete((result, error) ->
                Bukkit.getScheduler().runTask(plugin, () ->
                        finishImport(player, songs, pack, head, result, error)));
        return true;
    }

    /** Каталог: названия кликаются и подставляют готовую команду. */
    private void printMusicList(CommandSender sender, MusicSongs songs) {
        List<MusicSongs.Song> all = songs.list();
        if (all.isEmpty()) {
            sender.sendMessage(messages.text("no-tracks"));
            return;
        }
        sender.sendMessage(messages.text("list-header"));
        for (MusicSongs.Song song : all) {
            String time = seconds(song.seconds());
            if (!(sender instanceof Player player)) {
                sender.sendMessage("§8• §f" + song.title() + " §8(" + time + ")");
                continue;
            }
            Component line = Component.text("• ", NamedTextColor.DARK_GRAY)
                    .append(Component.text(song.title(), NamedTextColor.WHITE))
                    .append(Component.text(" (" + time + ")", NamedTextColor.DARK_GRAY))
                    .clickEvent(ClickEvent.suggestCommand("/f8 music \"" + song.title() + "\""))
                    .hoverEvent(HoverEvent.showText(Component.text(
                            "Взять на пластинку", NamedTextColor.GRAY)));
            player.sendMessage(line);
        }
        sender.sendMessage(messages.text("list-hint"));
    }

    /** Переписать пластинку в руке готовым треком каталога. */
    private boolean applyTrack(Player player, MusicSongs.Song song) {
        ItemStack hand = player.getInventory().getItemInMainHand();
        if (!CustomDisc.is(hand) && DiscTracks.songKey(hand) == null) {
            player.sendMessage(messages.text("need-disc"));
            return true;
        }
        player.getInventory().setItemInMainHand(
                CustomDisc.write(hand, song.id(), song.title(), song.ticks()));
        player.sendMessage(messages.text("applied", "name", song.title()));
        return true;
    }

    private void finishImport(Player player, MusicSongs songs, MusicPack pack, String title,
                              MusicImporter.Result result, Throwable error) {
        musicBusy.remove(player.getUniqueId());
        if (error != null) {
            Throwable cause = error.getCause() == null ? error : error.getCause();
            player.sendMessage(messages.text("error", "error", cause.getMessage()));
            return;
        }
        if (result == null || !Files.isRegularFile(result.file())) {
            player.sendMessage(messages.text("error", "error", "файл не скачался"));
            return;
        }
        if (result.seconds() <= 0) {
            player.sendMessage(messages.text("error", "error", "не прочитать длительность"));
            return;
        }
        if (result.seconds() > pack.maxSeconds()) {
            player.sendMessage(messages.text("too-long", "max", pack.maxSeconds()));
            return;
        }

        MusicSongs.Song song = songs.add(title, result.file(), result.seconds(), player.getName());
        if (song == null) {
            player.sendMessage(messages.text("error", "error", "трек не сохранился, смотрите лог"));
            return;
        }
        applyTrack(player, song);

        VoiceMusic voice = plugin.voiceMusic();
        if (voice != null && voice.enabled()) {
            // Звук идёт кадрами через Plasmo Voice: ни пака, ни пересборки.
            voice.prepare(song.id());
            return;
        }
        // Пак нужен только тем, у кого нет Plasmo Voice: собираем в фоне и пишем
        // отчёт в консоль, игроку в чат ничего не сыпем.
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            for (String line : pack.rebuild(songs)) plugin.getLogger().info(line);
            String url = pack.url();
            if (url.isEmpty()) return;
            Bukkit.getScheduler().runTask(plugin, () -> {
                for (Player online : Bukkit.getOnlinePlayers()) online.setResourcePack(url);
            });
        });
    }

    private void sendMusicHelp(CommandSender sender) {
        for (String line : messages.help()) sender.sendMessage(line);
    }

    private static String seconds(double seconds) {
        long total = Math.round(seconds);
        return String.format("%d:%02d", total / 60, total % 60);
    }

    /**
     * Разбор аргументов: кавычки склеивают слова в одно значение, без кавычек —
     * обычное деление по пробелам. {@code "Мой трек" "http://…"} → два значения.
     */
    static List<String> splitArguments(String text) {
        List<String> parts = new ArrayList<>();
        if (text == null || text.isBlank()) return parts;
        StringBuilder current = new StringBuilder();
        boolean quoted = false;
        for (char ch : text.toCharArray()) {
            if (ch == '"') {
                if (quoted) {
                    parts.add(current.toString().trim());
                    current.setLength(0);
                }
                quoted = !quoted;
                continue;
            }
            if (!quoted && Character.isWhitespace(ch)) {
                if (current.length() > 0) {
                    parts.add(current.toString().trim());
                    current.setLength(0);
                }
                continue;
            }
            current.append(ch);
        }
        if (current.length() > 0) parts.add(current.toString().trim());
        return parts;
    }

    private static boolean isNumberOrClear(String raw) {
        if (raw.equalsIgnoreCase("clear") || raw.equalsIgnoreCase("трезв")) return true;
        try {
            Integer.parseInt(raw);
            return true;
        } catch (NumberFormatException ex) {
            return false;
        }
    }
}
