package com.yourserver.adaptation;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockRedstoneEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * АПВШ — аппарат для создания и наполнения сигарет и другого.
 *
 * <p>Кастомный блок CraftEngine {@code f8resurs:apvsh} с моделью и текстурой
 * {@code copper_note_block.json}.
 *
 * <p>Меню АПВШ: 3 ряда по 9 слотов (27 слотов).
 * <ul>
 *   <li>1-й ряд (слоты 0..8) и 3-й ряд (слоты 18..26) забиты серой стеклянной
 *       панелью, с которой нельзя взаимодействовать.</li>
 *   <li>2-й ряд:
 *       <ul>
 *         <li>1-й, 7-й, 9-й слоты (абсолютные 9, 15, 17) заблокированы серой панелью;</li>
 *         <li>слоты 2..6 (абсолютные 10..14) — 5 слотов для наполнения (порох, сахар,
 *             кристалл призмарина; для кассеты — пластинки, по одной песне на слот);</li>
 *         <li>8-й слот (абсолютный 16) — предмет для наполнения (бумага в количестве
 *             1 шт., кассета, либо готовая сигарета после сборки).</li>
 *       </ul>
 *   </li>
 * </ul>
 *
 * <p>Сборка по редстоун-сигналу: при подаче сигнала на блок АПВШ бумага и весь
 * порох из слотов наполнения расходуются, проигрывается звук удара наковальни
 * и на месте бумаги появляется готовая сигарета. Модель зависит от количества
 * начинки: 1..8 — маленькая, 9..20 — обычная, 21+ — большая.
 */
public final class Apvsh implements Listener {

    public static final String MENU_TITLE = "§8АПВШ";
    public static final int INVENTORY_SIZE = 27;

    /** Слоты, заблокированные стеклянными панелями: ряды 1 и 3, а также 1, 7, 9 слоты ряда 2. */
    public static final Set<Integer> PANE_SLOTS = Set.of(
            0, 1, 2, 3, 4, 5, 6, 7, 8,
            9, 15, 17,
            18, 19, 20, 21, 22, 23, 24, 25, 26
    );

    /** 5 слотов для наполнения во втором ряду (индексы 10..14). */
    public static final Set<Integer> FILLING_SLOTS = Set.of(10, 11, 12, 13, 14);

    /** Те же слоты по порядку слева направо: от него зависит порядок песен на кассете. */
    public static final List<Integer> FILLING_ORDER = List.of(10, 11, 12, 13, 14);

    /** Разрешённые материалы для наполнения: порох, сахар, кристалл призмарина и пластинка. */
    public static boolean isAllowedFilling(ItemStack item) {
        if (item == null) return false;
        // Пластинка в слоте наполнения — будущая песня кассеты из слота бумаги.
        if (DiscTracks.tokenOf(item) != null) return true;
        return isAllowedFilling(item.getType());
    }

    /** Что можно положить в слот бумаги: обычная бумага или кассета. */
    public static boolean isPaperSlotItem(ItemStack item) {
        if (item == null || item.getType() == Material.AIR) return false;
        if (Cassette.is(item)) return true;
        return item.getType() == Material.PAPER && !Cigarette.isCigarette(item);
    }

    public static boolean isAllowedFilling(Material material) {
        return material == Material.GUNPOWDER || material == Material.SUGAR || material == Material.PRISMARINE_CRYSTALS;
    }

    /** Слот для наполняемого предмета (бумага) во втором ряду (индекс 16). */
    public static final int PAPER_SLOT = 16;

    private static final BlockFace[] CARTESIAN_FACES = {
            BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST, BlockFace.UP, BlockFace.DOWN
    };

    private final JavaPlugin plugin;
    private final NamespacedKey apvshBlockKey;
    private final File configFile;
    private final FileConfiguration apvshData;
    private final BatchedYamlFile storage;

    private final Map<String, Inventory> openInventories = new HashMap<>();

    /** Кто последним открывал АПВШ: этим именем подписывается запись кассеты. */
    private final Map<String, String> lastToucher = new HashMap<>();

    /** Каталог записанных кассет: data/kassety.yml. */
    private final CassetteCatalog cassetteCatalog;
    private final Map<String, Location> trackedBlocks = new HashMap<>();
    private final PowerEdgeTracker powerEdges = new PowerEdgeTracker();
    private BukkitTask powerTask;
    private boolean shuttingDown;

    public Apvsh(JavaPlugin plugin, AsyncTextWriter dataWriter) {
        this(plugin, dataWriter, null);
    }

    public Apvsh(JavaPlugin plugin, AsyncTextWriter dataWriter, CassetteCatalog cassetteCatalog) {
        this.plugin = plugin;
        this.cassetteCatalog = cassetteCatalog;
        this.apvshBlockKey = new NamespacedKey(plugin, "apvsh_block");
        this.configFile = Layout.data(plugin, "apvsh.yml").toFile();

        if (!configFile.exists()) {
            try {
                configFile.getParentFile().mkdirs();
                configFile.createNewFile();
            } catch (IOException ex) {
                plugin.getLogger().severe("Не удалось создать apvsh.yml: " + ex.getMessage());
            }
        }
        this.apvshData = YamlConfiguration.loadConfiguration(configFile);
        this.storage = new BatchedYamlFile(plugin, dataWriter, configFile.toPath(), apvshData::saveToString);

        loadAllBlocks();
        powerTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tickRedstone, 1L, 1L);

        String diagnosis = CraftEngineApvsh.diagnosis();
        plugin.getLogger().info("АПВШ: "
                + (diagnosis.isEmpty()
                ? "блок CraftEngine " + CraftEngineApvsh.ID + " зарегистрирован."
                : diagnosis));
    }

    /** Держатель инвентаря для однозначного распознавания меню блока АПВШ. */
    public static final class ApvshHolder implements InventoryHolder {
        private final String blockKey;
        private final Location location;
        private Inventory inventory;

        ApvshHolder(String blockKey, Location location) {
            this.blockKey = blockKey;
            this.location = location;
        }

        void setInventory(Inventory inventory) {
            this.inventory = inventory;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }

        public String getBlockKey() {
            return blockKey;
        }

        public Location getLocation() {
            return location;
        }
    }

    /** Создаёт стеклянную панель-заглушку. */
    public static ItemStack createPane() {
        ItemStack pane = new ItemStack(Material.GRAY_STAINED_GLASS_PANE);
        ItemMeta meta = pane.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.empty());
            pane.setItemMeta(meta);
        }
        return pane;
    }

    /** Создаёт предмет блока АПВШ для инвентаря игрока и меню /f8. */
    public ItemStack createApvshBlockItem() {
        ItemStack item = new ItemStack(Material.NOTE_BLOCK);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.itemName(Component.text("АПВШ", NamedTextColor.GOLD).decoration(TextDecoration.ITALIC, false));
            meta.lore(List.of(
                    Component.text("Аппарат для создания и наполнения сигарет", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false),
                    Component.text("Поставьте и нажмите ПКМ, чтобы открыть меню", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false)
            ));
            meta.setItemModel(new NamespacedKey("f8resurs", "apvsh"));
            meta.getPersistentDataContainer().set(apvshBlockKey, PersistentDataType.BYTE, (byte) 1);
            item.setItemMeta(meta);
        }
        return item;
    }

    /** Проверяет, является ли предмет блоком АПВШ. */
    public boolean isApvshItem(ItemStack item) {
        if (item == null || !item.hasItemMeta()) {
            return false;
        }
        return item.getItemMeta().getPersistentDataContainer().has(apvshBlockKey, PersistentDataType.BYTE);
    }

    /** Проверяет, является ли блок в мире кастомным блоком АПВШ. */
    public boolean isApvshBlock(Block block) {
        return CraftEngineApvsh.isApvsh(block);
    }

    static String blockKey(Block block) {
        return block.getWorld().getName() + "_" + block.getX() + "_" + block.getY() + "_" + block.getZ();
    }

    static String blockKey(Location loc) {
        return loc.getWorld().getName() + "_" + loc.getBlockX() + "_" + loc.getBlockY() + "_" + loc.getBlockZ();
    }

    private Location locationFromKey(String key) {
        int zSeparator = key.lastIndexOf('_');
        int ySeparator = key.lastIndexOf('_', zSeparator - 1);
        int xSeparator = key.lastIndexOf('_', ySeparator - 1);
        if (xSeparator <= 0) {
            return null;
        }
        String worldName = key.substring(0, xSeparator);
        World world = Bukkit.getWorld(worldName);
        if (world == null) {
            return null;
        }
        try {
            int x = Integer.parseInt(key.substring(xSeparator + 1, ySeparator));
            int y = Integer.parseInt(key.substring(ySeparator + 1, zSeparator));
            int z = Integer.parseInt(key.substring(zSeparator + 1));
            return new Location(world, x, y, z);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private void loadAllBlocks() {
        ConfigurationSection section = apvshData.getConfigurationSection("blocks");
        if (section == null) {
            return;
        }
        for (String key : section.getKeys(false)) {
            Location loc = locationFromKey(key);
            if (loc != null) {
                trackedBlocks.put(key, loc);
            }
        }
    }

    /** Получает или создаёт инвентарь для указанного блока АПВШ. */
    public Inventory getOrCreateInventory(Block block, String key) {
        Inventory existing = openInventories.get(key);
        if (existing != null) {
            return existing;
        }
        ApvshHolder holder = new ApvshHolder(key, block.getLocation());
        Inventory inv = Bukkit.createInventory(holder, INVENTORY_SIZE, Component.text(MENU_TITLE));
        holder.setInventory(inv);

        // Заполняем ряды и слоты заблокированными панелями
        ItemStack pane = createPane();
        for (int slot : PANE_SLOTS) {
            inv.setItem(slot, pane);
        }

        // Загружаем сохранённые предметы наполнения и бумаги
        ConfigurationSection blockSection = apvshData.getConfigurationSection("blocks." + key);
        if (blockSection != null) {
            for (int s : FILLING_SLOTS) {
                ItemStack item = blockSection.getItemStack("slot_" + s);
                if (item != null) {
                    inv.setItem(s, item);
                }
            }
            ItemStack paper = blockSection.getItemStack("slot_" + PAPER_SLOT);
            if (paper != null) {
                inv.setItem(PAPER_SLOT, paper);
            }
        }

        openInventories.put(key, inv);
        return inv;
    }

    private void saveInventory(String key, Inventory inv) {
        boolean hasAny = false;
        for (int s : FILLING_SLOTS) {
            ItemStack item = inv.getItem(s);
            if (item != null && item.getType() != Material.AIR) {
                apvshData.set("blocks." + key + ".slot_" + s, item);
                hasAny = true;
            } else {
                apvshData.set("blocks." + key + ".slot_" + s, null);
            }
        }
        ItemStack paper = inv.getItem(PAPER_SLOT);
        if (paper != null && paper.getType() != Material.AIR) {
            apvshData.set("blocks." + key + ".slot_" + PAPER_SLOT, paper);
            hasAny = true;
        } else {
            apvshData.set("blocks." + key + ".slot_" + PAPER_SLOT, null);
        }

        if (!hasAny) {
            apvshData.set("blocks." + key, null);
        }
        storage.markDirty();
    }

    /**
     * Запись кассеты: кассета лежит в слоте бумаги, пластинки — в слотах наполнения
     * (одна пластинка — одна песня, порядок слева направо). Пластинки остаются на
     * месте: забрать их можно в любой момент. Записанную кассету перезаписать нельзя.
     */
    private boolean recordCassette(ItemStack cassetteItem, Inventory inv, Block block, String key) {
        if (Cassette.isRecorded(cassetteItem)) {
            return false;
        }

        List<String> discs = new ArrayList<>();
        for (int slot : FILLING_ORDER) {
            ItemStack filling = inv.getItem(slot);
            if (filling == null || filling.getType() == Material.AIR) continue;
            // Токен: имя материала ванильной пластинки или #<номер> своей музыки.
            String token = DiscTracks.tokenOf(filling);
            if (token == null) continue;
            discs.add(token);
            if (discs.size() >= Cassette.MAX_TRACKS) break;
        }
        if (discs.isEmpty()) {
            return false;
        }

        ItemStack recorded = Cassette.record(cassetteItem, discs);
        if (!Cassette.isRecorded(recorded)) {
            return false;
        }
        inv.setItem(PAPER_SLOT, recorded);

        Location soundLoc = block.getLocation().add(0.5, 0.5, 0.5);
        block.getWorld().playSound(soundLoc, Sound.BLOCK_ANVIL_USE, SoundCategory.BLOCKS, 1.0F, 1.0F);

        saveInventory(key, inv);
        if (cassetteCatalog != null) {
            cassetteCatalog.recorded(Cassette.id(recorded), lastToucher.getOrDefault(key, ""),
                    Cassette.tracks(recorded));
        }
        return true;
    }

    /**
     * Сборка сигареты: при наличии бумаги в 8 слоте (PAPER_SLOT) и пороха в
     * слотах наполнения (10..14) бумага и порох расходуются, проигрывается
     * звук наковальни, и на месте бумаги появляется готовая сигарета.
     */
    public boolean craft(Block block, String key) {
        Inventory inv = getOrCreateInventory(block, key);

        ItemStack paperItem = inv.getItem(PAPER_SLOT);

        // Кассета в слоте бумаги: сигнал не крутит сигарету, а записывает пластинки.
        if (Cassette.is(paperItem)) {
            return recordCassette(paperItem, inv, block, key);
        }

        if (paperItem == null || paperItem.getType() != Material.PAPER || Cigarette.isCigarette(paperItem)) {
            return false;
        }

        int totalGunpowder = 0;
        int totalSugar = 0;
        int totalPrismarine = 0;
        for (int s : FILLING_SLOTS) {
            ItemStack filling = inv.getItem(s);
            if (filling != null) {
                if (filling.getType() == Material.GUNPOWDER) {
                    totalGunpowder += filling.getAmount();
                } else if (filling.getType() == Material.SUGAR) {
                    totalSugar += filling.getAmount();
                } else if (filling.getType() == Material.PRISMARINE_CRYSTALS) {
                    totalPrismarine += filling.getAmount();
                }
            }
        }

        if (totalGunpowder <= 0 && totalSugar <= 0 && totalPrismarine <= 0) {
            return false;
        }

        // 1. Расходуем бумагу
        if (paperItem.getAmount() > 1) {
            paperItem.setAmount(paperItem.getAmount() - 1);
        } else {
            inv.setItem(PAPER_SLOT, null);
        }

        // 2. Расходуем всё наполнение из слотов наполнения
        for (int s : FILLING_SLOTS) {
            inv.setItem(s, null);
        }

        // 3. Создаём готовую сигарету с начинкой
        ItemStack cigarette = Cigarette.createWithFilling(totalGunpowder, totalSugar, totalPrismarine);
        inv.setItem(PAPER_SLOT, cigarette);

        // 4. Проигрываем звук удара наковальни
        Location soundLoc = block.getLocation().add(0.5, 0.5, 0.5);
        block.getWorld().playSound(soundLoc, Sound.BLOCK_ANVIL_USE, SoundCategory.BLOCKS, 1.0F, 1.0F);

        // 5. Сохраняем обновлённый инвентарь блока
        saveInventory(key, inv);
        return true;
    }

    // ===== РЕДСТОУН =====

    private void tickRedstone() {
        var iterator = trackedBlocks.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            Location location = entry.getValue();
            World world = location.isWorldLoaded() ? location.getWorld() : null;
            if (world == null || !world.isChunkLoaded(location.getBlockX() >> 4, location.getBlockZ() >> 4)) {
                powerEdges.remove(entry.getKey());
                continue;
            }
            Block block = world.getBlockAt(location);
            if (!isApvshBlock(block)) {
                powerEdges.remove(entry.getKey());
                iterator.remove();
                continue;
            }
            observePower(entry.getKey(), block);
        }
    }

    private void observePower(String key, Block block) {
        if (powerEdges.update(key, hasPower(block))) {
            craft(block, key);
        }
    }

    private boolean hasPower(Block block) {
        return block.isBlockPowered() || block.isBlockIndirectlyPowered();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onRedstoneChange(BlockRedstoneEvent event) {
        Block source = event.getBlock();
        for (BlockFace face : CARTESIAN_FACES) {
            Block neighbor = source.getRelative(face);
            if (isApvshBlock(neighbor)) {
                String key = blockKey(neighbor);
                observePower(key, neighbor);
            }
        }
    }

    // ===== УСТАНОВКА И РАЗРУШЕНИЕ БЛОКА =====

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        ItemStack item = event.getItemInHand();
        if (!isApvshItem(item)) {
            return;
        }

        Block block = event.getBlockPlaced();
        if (!CraftEngineApvsh.ready()) {
            event.setCancelled(true);
            event.getPlayer().sendMessage(Component.text(
                    "§cНе удалось поставить АПВШ: " + CraftEngineApvsh.diagnosis()));
            return;
        }

        if (!CraftEngineApvsh.place(block)) {
            event.setCancelled(true);
            event.getPlayer().sendMessage(Component.text(
                    "§cНе удалось поставить АПВШ: CraftEngine не принял блок " + CraftEngineApvsh.ID));
            return;
        }
        String key = blockKey(block);
        trackedBlocks.put(key, block.getLocation());
        powerEdges.update(key, hasPower(block));

        // Клиент предсказал нотный блок. Возвращаем ему настоящее состояние,
        // чтобы модель появилась сразу.
        event.getPlayer().sendBlockChange(block.getLocation(), block.getBlockData());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        Block block = event.getBlock();
        if (!isApvshBlock(block)) {
            return;
        }

        String key = blockKey(block);
        Inventory inv = openInventories.get(key);
        if (inv != null) {
            for (var viewer : new ArrayList<>(inv.getViewers())) {
                viewer.closeInventory();
            }
        } else {
            inv = getOrCreateInventory(block, key);
        }

        event.setDropItems(false);

        if (event.getPlayer().getGameMode() != GameMode.CREATIVE) {
            block.getWorld().dropItemNaturally(block.getLocation(), createApvshBlockItem());
        }

        dropContents(block, inv);

        openInventories.remove(key);
        trackedBlocks.remove(key);
        powerEdges.remove(key);
        apvshData.set("blocks." + key, null);
        storage.markDirty();

        CraftEngineApvsh.remove(block);
    }

    private void dropContents(Block block, Inventory inv) {
        if (inv == null) {
            return;
        }
        Location loc = block.getLocation().add(0.5, 0.5, 0.5);
        for (int s : FILLING_SLOTS) {
            ItemStack item = inv.getItem(s);
            if (item != null && item.getType() != Material.AIR) {
                block.getWorld().dropItemNaturally(loc, item);
            }
        }
        ItemStack paper = inv.getItem(PAPER_SLOT);
        if (paper != null && paper.getType() != Material.AIR) {
            block.getWorld().dropItemNaturally(loc, paper);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        explodeCleanup(event.blockList());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        explodeCleanup(event.blockList());
    }

    private void explodeCleanup(List<Block> blocks) {
        boolean changed = false;
        for (Iterator<Block> it = blocks.iterator(); it.hasNext(); ) {
            Block block = it.next();
            if (!isApvshBlock(block)) {
                continue;
            }
            String key = blockKey(block);
            Inventory inv = openInventories.remove(key);
            if (inv == null) {
                inv = getOrCreateInventory(block, key);
            }
            dropContents(block, inv);
            block.getWorld().dropItemNaturally(block.getLocation(), createApvshBlockItem());
            trackedBlocks.remove(key);
            powerEdges.remove(key);
            apvshData.set("blocks." + key, null);
            it.remove();
            block.setType(Material.AIR, false);
            CraftEngineApvsh.remove(block);
            changed = true;
        }
        if (changed) {
            storage.markDirty();
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent event) {
        if (containsApvshBlock(event.getBlocks())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent event) {
        if (containsApvshBlock(event.getBlocks())) {
            event.setCancelled(true);
        }
    }

    private boolean containsApvshBlock(List<Block> blocks) {
        for (Block b : blocks) {
            if (isApvshBlock(b)) {
                return true;
            }
        }
        return false;
    }

    // ===== ВЗАИМОДЕЙСТВИЕ И МЕНЮ =====

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlayerInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        Block block = event.getClickedBlock();
        if (block == null || !isApvshBlock(block)) {
            return;
        }

        Player player = event.getPlayer();
        if (ContainerInteraction.bypassMenu(player.isSneaking(),
                player.getInventory().getItemInMainHand().getType().isAir(),
                player.getInventory().getItemInOffHand().getType().isAir())) {
            return;
        }

        event.setCancelled(true);
        if (event.getHand() == EquipmentSlot.HAND) {
            String key = blockKey(block);
            Inventory inv = getOrCreateInventory(block, key);
            player.openInventory(inv);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof ApvshHolder holder)) {
            return;
        }

        int rawSlot = event.getRawSlot();
        if (rawSlot < 0) {
            return;
        }

        Inventory top = event.getView().getTopInventory();
        lastToucher.put(holder.getBlockKey(), event.getWhoClicked().getName());

        if (rawSlot < INVENTORY_SIZE) {
            // Клик в верхнем инвентаре (меню АПВШ)
            if (PANE_SLOTS.contains(rawSlot) || event.getAction() == InventoryAction.COLLECT_TO_CURSOR) {
                event.setCancelled(true);
                return;
            }

            if (FILLING_SLOTS.contains(rawSlot)) {
                // В слоты для наполнения можно класть только порох и сахар (до 64 шт.)
                if (event.getClick() == ClickType.NUMBER_KEY) {
                    ItemStack hotbar = event.getWhoClicked().getInventory().getItem(event.getHotbarButton());
                    if (hotbar != null && hotbar.getType() != Material.AIR && !isAllowedFilling(hotbar)) {
                        event.setCancelled(true);
                        return;
                    }
                } else if (event.getClick() == ClickType.SWAP_OFFHAND) {
                    ItemStack offhand = event.getWhoClicked().getInventory().getItemInOffHand();
                    if (offhand != null && offhand.getType() != Material.AIR && !isAllowedFilling(offhand)) {
                        event.setCancelled(true);
                        return;
                    }
                } else {
                    ItemStack cursor = event.getCursor();
                    if (cursor != null && cursor.getType() != Material.AIR && !isAllowedFilling(cursor)) {
                        event.setCancelled(true);
                        return;
                    }
                }
            } else if (rawSlot == PAPER_SLOT) {
                // В слот для бумаги можно класть только бумагу в количестве 1 шт.
                // Забирать предметы (бумагу или готовую сигарету) разрешено свободно.
                if (event.getClick() == ClickType.NUMBER_KEY) {
                    ItemStack hotbar = event.getWhoClicked().getInventory().getItem(event.getHotbarButton());
                    if (hotbar != null && hotbar.getType() != Material.AIR) {
                        if (!isPaperSlotItem(hotbar) || hotbar.getAmount() > 1) {
                            event.setCancelled(true);
                            return;
                        }
                    }
                } else if (event.getClick() == ClickType.SWAP_OFFHAND) {
                    ItemStack offhand = event.getWhoClicked().getInventory().getItemInOffHand();
                    if (offhand != null && offhand.getType() != Material.AIR) {
                        if (!isPaperSlotItem(offhand) || offhand.getAmount() > 1) {
                            event.setCancelled(true);
                            return;
                        }
                    }
                } else {
                    ItemStack cursor = event.getCursor();
                    if (cursor != null && cursor.getType() != Material.AIR) {
                        if (!isPaperSlotItem(cursor)) {
                            event.setCancelled(true);
                            return;
                        }
                        ItemStack current = top.getItem(PAPER_SLOT);
                        if (current != null && current.getType() != Material.AIR) {
                            event.setCancelled(true);
                            return;
                        }
                        if (cursor.getAmount() > 1) {
                            event.setCancelled(true);
                            ItemStack singlePaper = cursor.clone();
                            singlePaper.setAmount(1);
                            top.setItem(PAPER_SLOT, singlePaper);
                            cursor.setAmount(cursor.getAmount() - 1);
                            event.getWhoClicked().setItemOnCursor(cursor);
                            saveInventory(holder.getBlockKey(), top);
                            return;
                        }
                    }
                }
            }
        } else {
            // Клик в инвентаре игрока
            if (event.isShiftClick()) {
                ItemStack clicked = event.getCurrentItem();
                if (clicked == null || clicked.getType() == Material.AIR) {
                    return;
                }
                event.setCancelled(true);

                if (DiscTracks.tokenOf(clicked) != null) {
                    // Пластинки раскладываем по одной в свободные слоты: одна пластинка —
                    // одна песня кассеты. Стопкой они записались бы как одна песня.
                    int toAdd = clicked.getAmount();
                    for (int s : FILLING_ORDER) {
                        if (toAdd <= 0) break;
                        ItemStack existing = top.getItem(s);
                        if (existing != null && existing.getType() != Material.AIR) continue;
                        ItemStack single = clicked.clone();
                        single.setAmount(1);
                        top.setItem(s, single);
                        toAdd--;
                    }
                    if (toAdd <= 0) {
                        event.getClickedInventory().setItem(event.getSlot(), null);
                    } else {
                        clicked.setAmount(toAdd);
                        event.getClickedInventory().setItem(event.getSlot(), clicked);
                    }
                    saveInventory(holder.getBlockKey(), top);
                    return;
                } else if (isAllowedFilling(clicked)) {
                    Material fillingType = clicked.getType();
                    int toAdd = clicked.getAmount();
                    // 1 проход: складываем в уже существующие неполные стопки того же материала
                    for (int s : FILLING_SLOTS) {
                        ItemStack existing = top.getItem(s);
                        if (existing != null && existing.getType() == fillingType) {
                            int space = 64 - existing.getAmount();
                            if (space > 0) {
                                int add = Math.min(space, toAdd);
                                existing.setAmount(existing.getAmount() + add);
                                top.setItem(s, existing);
                                toAdd -= add;
                                if (toAdd <= 0) break;
                            }
                        }
                    }
                    // 2 проход: выкладываем в пустые слоты наполнения
                    if (toAdd > 0) {
                        for (int s : FILLING_SLOTS) {
                            ItemStack existing = top.getItem(s);
                            if (existing == null || existing.getType() == Material.AIR) {
                                int add = Math.min(64, toAdd);
                                ItemStack stack = clicked.clone();
                                stack.setAmount(add);
                                top.setItem(s, stack);
                                toAdd -= add;
                                if (toAdd <= 0) break;
                            }
                        }
                    }
                    if (toAdd <= 0) {
                        event.getClickedInventory().setItem(event.getSlot(), null);
                    } else {
                        clicked.setAmount(toAdd);
                        event.getClickedInventory().setItem(event.getSlot(), clicked);
                    }
                    saveInventory(holder.getBlockKey(), top);
                    return;
                } else if (isPaperSlotItem(clicked)) {
                    ItemStack current = top.getItem(PAPER_SLOT);
                    if (current == null || current.getType() == Material.AIR) {
                        ItemStack singlePaper = clicked.clone();
                        singlePaper.setAmount(1);
                        top.setItem(PAPER_SLOT, singlePaper);
                        if (clicked.getAmount() > 1) {
                            clicked.setAmount(clicked.getAmount() - 1);
                            event.getClickedInventory().setItem(event.getSlot(), clicked);
                        } else {
                            event.getClickedInventory().setItem(event.getSlot(), null);
                        }
                        saveInventory(holder.getBlockKey(), top);
                    }
                    return;
                }
                // Любые другие предметы при шифт-клике блокируются
                return;
            }
        }

        if (plugin.isEnabled()) {
            Bukkit.getScheduler().runTask(plugin, () -> saveInventory(holder.getBlockKey(), top));
        } else {
            saveInventory(holder.getBlockKey(), top);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInventoryDrag(InventoryDragEvent event) {
        if (!(event.getInventory().getHolder() instanceof ApvshHolder holder)) {
            return;
        }
        for (int rawSlot : event.getRawSlots()) {
            if (rawSlot < INVENTORY_SIZE) {
                if (PANE_SLOTS.contains(rawSlot)) {
                    event.setCancelled(true);
                    return;
                }
                if (FILLING_SLOTS.contains(rawSlot)) {
                    ItemStack dragged = event.getOldCursor();
                    if (dragged == null || !isAllowedFilling(dragged)) {
                        event.setCancelled(true);
                        return;
                    }
                }
                if (rawSlot == PAPER_SLOT) {
                    ItemStack dragged = event.getOldCursor();
                    if (!isPaperSlotItem(dragged)) {
                        event.setCancelled(true);
                        return;
                    }
                    ItemStack newSlotItem = event.getNewItems().get(rawSlot);
                    if (newSlotItem != null && newSlotItem.getAmount() > 1) {
                        event.setCancelled(true);
                        return;
                    }
                }
            }
        }
        saveInventory(holder.getBlockKey(), event.getInventory());
    }

    @EventHandler
    public void onInventoryClose(InventoryCloseEvent event) {
        if (!(event.getInventory().getHolder() instanceof ApvshHolder holder)) {
            return;
        }
        lastToucher.put(holder.getBlockKey(), event.getPlayer().getName());
        saveInventory(holder.getBlockKey(), event.getInventory());
    }

    public void disable() {
        shuttingDown = true;
        if (powerTask != null) {
            powerTask.cancel();
            powerTask = null;
        }
        for (Inventory inv : openInventories.values()) {
            for (var viewer : new ArrayList<>(inv.getViewers())) {
                viewer.closeInventory();
            }
        }
        openInventories.clear();
        trackedBlocks.clear();
        powerEdges.clear();
        storage.flushBlocking();
    }
}
