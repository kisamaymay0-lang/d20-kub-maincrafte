package com.yourserver.adaptation;

import net.md_5.bungee.api.ChatColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.Particle;
import org.bukkit.Color;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.AnvilInventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

public class AdaptationPlugin extends JavaPlugin implements Listener {

    private final Map<UUID, Map<String, Integer>> damageCounters = new HashMap<>();
    private final Map<UUID, Map<String, Integer>> superDamageCounters = new HashMap<>();

    private final Map<UUID, BukkitTask> activeTimers = new HashMap<>();
    private final Map<UUID, String> activeAdaptations = new HashMap<>();
    private final Map<UUID, Boolean> superAdaptations = new HashMap<>();

    private final DamageHitLimiter damageHitLimiter = new DamageHitLimiter();

    private final Map<UUID, BossBar> activeBossBars = new HashMap<>();
    private final Map<UUID, Double> activeTimesLeft = new HashMap<>();
    private final Map<UUID, Double> activeMaxTimes = new HashMap<>();

    private final Map<UUID, Long> cooldownEndTimes = new HashMap<>();

    /** Все файлы settings/ как один конфиг — см. {@link PluginSettings}. */
    private final PluginSettings settings = new PluginSettings(this);

    private AsyncTextWriter dataWriter;
    private DiceRollListener diceRollListener;
    private RollbackListener rollbackListener;
    private FlaskListener flaskListener;
    private CopperBlockListener copperBlockListener;
    private CaviarListener caviarListener;
    private WinterFishing winterFishing;
    private AncientJug ancientJug;
    private PetManager petManager;
    /** Второй питомец — «живая корона» из /f8 pet 2. */
    private CrownPet crownPet;
    /** Сообщения игроков над головой: та же надпись, что у питомцев, но без звука. */
    private ChatBubble chatBubble;
    private CatBattleManager catBattleManager;
    private Apvsh apvsh;
    private SweetBerryBlock sweetBerryBlock;
    private Shaker shaker;

    /** Последняя ошибка чтения settings/recipe-poilo.yml — её показывает /f8 drinks. */
    private volatile String lastDrinkError = null;

    /** Последняя ошибка чтения data/napitki/napitki.yml — её показывает /f8 drinks. */
    private volatile String lastBarrelError = null;
    /** Рюмка из RP Engine: налить напиток прямо из шейкера. */
    private ShotGlass shotGlass;
    private BambooBarrel bambooBarrel;
    /** Опьянение: невидимая шкала, стадии, тошнота и похмелье. */
    private DrunkManager drunk;
    Resin resin;
    /** Сигарета из /f8: тикает шкалу тяги и дым, поэтому нужен доступ на выключении. */
    private Cigarette cigarette;
    /** Политые кораллы: список живёт в файле, поэтому нужен доступ на выключении. */
    private CoralCare coralCare;
    /** Каталог записанных кассет: data/kassety.yml. */
    private CassetteCatalog cassetteCatalog;
    /** Своя музыка: каталог треков и музыка в ресурспаке. */
    private MusicSongs musicSongs;
    private MusicPack musicPack;
    private VoiceMusic voiceMusic;
    private SpecialCatch specialCatch;
    private ConstellationManager constellationManager;
    private ProfileManager profileManager;

    private final Particle.DustOptions meleeDust =
            new Particle.DustOptions(Color.fromRGB(255, 0, 0), 1.2f);

    private final Particle.DustOptions rangedDust =
            new Particle.DustOptions(Color.fromRGB(0, 255, 0), 1.2f);

    private final Particle.DustOptions magicDust =
            new Particle.DustOptions(Color.fromRGB(200, 0, 255), 1.2f);

@Override
public void onEnable() {
    // Раскладка папки: настройки в settings/, контент в content/, данные в data/.
    // Переезд идёт до ConfigSync, иначе комплект занял бы места старых файлов.
    // Прежний общий config.yml уходит в config.yml.old — значения можно посмотреть.
    Layout.migrateLegacy(this);
    // Файлы настроек держим полными: чего в них нет — дописываем из комплекта (значения владельца
    // не трогаем), сломанный файл уходит в копию и заменяется новым.
    ConfigSync.sync(this);
    settings.reload();
    dataWriter = new AsyncTextWriter(getLogger());

    getServer().getPluginManager().registerEvents(
            this,
            this
    );

    diceRollListener =
            new DiceRollListener(this);

    getServer().getPluginManager().registerEvents(
            diceRollListener,
            this
    );

    flaskListener =
            new FlaskListener(this);

    getServer().getPluginManager().registerEvents(
            flaskListener,
            this
    );

    rollbackListener =
            new RollbackListener(this);

    getServer().getPluginManager().registerEvents(
            rollbackListener,
            this
    );

    // Своя музыка: треки и пак. Оба нужны и медному блоку (проигрывание), и /f8 music.
    try {
        musicPack = new MusicPack(this);
        musicSongs = new MusicSongs(this, dataWriter);
        try {
            voiceMusic = new VoiceMusic(this, musicPack, musicSongs);
        } catch (RuntimeException error) {
            getLogger().log(java.util.logging.Level.WARNING, "Музыка: голосовой чат не подключился", error);
            voiceMusic = null;
        }
    } catch (Throwable error) {
        getLogger().log(java.util.logging.Level.WARNING, "Музыка: каталог треков не открылся", error);
    }

    try {
        cassetteCatalog = new CassetteCatalog(this, dataWriter);
    } catch (Throwable error) {
        cassetteCatalog = null;
        getLogger().log(java.util.logging.Level.WARNING, "Кассета: каталог data/kassety.yml не открылся — "
                + "записи кассет не будут сохраняться в файл", error);
    }

    copperBlockListener =
            new CopperBlockListener(this, dataWriter, cassetteCatalog, musicPack, voiceMusic);

    getServer().getPluginManager().registerEvents(
            copperBlockListener,
            this
    );

    caviarListener =
            new CaviarListener(this);

    getServer().getPluginManager().registerEvents(
            caviarListener,
            this
    );

    winterFishing = new WinterFishing(this);
    getServer().getPluginManager().registerEvents(winterFishing, this);

    // Уход за блоками руками: вода по меди и кораллам, блок света спрятанной
    // рамкой — всё это шифт + ПКМ, отдельными слушателями.
    getServer().getPluginManager().registerEvents(new CopperCare(copperBlockListener), this);

    coralCare = new CoralCare(this, dataWriter);
    getServer().getPluginManager().registerEvents(coralCare, this);

    getServer().getPluginManager().registerEvents(new LightBlocks(this), this);
    getServer().getPluginManager().registerEvents(new FrameVeil(), this);
    getServer().getPluginManager().registerEvents(new PaintingListener(), this);

    ancientJug = new AncientJug(this, dataWriter);
    getServer().getPluginManager().registerEvents(ancientJug, this);

    petManager = new PetManager(this);
    getServer().getPluginManager().registerEvents(petManager, this);

    // Второй питомец: корона над головой, /f8 pet 2.
    crownPet = new CrownPet(this);
    getServer().getPluginManager().registerEvents(crownPet, this);

    // Сообщения игроков над головой — та же надпись, без звука.
    chatBubble = new ChatBubble(this, crownPet);
    getServer().getPluginManager().registerEvents(chatBubble, this);

    // Дикие коты: дуэли тикаются вместе с питомцами, но не связаны с их сущностями.
    catBattleManager = new CatBattleManager(this);
    getServer().getPluginManager().registerEvents(catBattleManager, this);

    // АПВШ — аппарат для создания и наполнения сигарет и другого.
    apvsh = new Apvsh(this, dataWriter, cassetteCatalog);
    getServer().getPluginManager().registerEvents(apvsh, this);

    // Кассета: бесформенный крафт, окрашивание красителем при крафте, перекраска
    // и плавка в незерский кирпич. Каждый шаг в своём try: если сервер не примет
    // какой-то рецепт, остальные возможности и весь плагин должны остаться живыми.
    Cassette cassetteItem = null;
    try {
        cassetteItem = new Cassette(this);
        cassetteItem.registerRecipes();
        getServer().getPluginManager().registerEvents(new CassetteListener(cassetteCatalog), this);
    } catch (Throwable error) {
        getLogger().log(java.util.logging.Level.WARNING, "Кассета: крафты не зарегистрировались — "
                + "предмет останется только у тех, у кого уже есть", error);
    }
    try {
        // Плавки у кассет нет: предмет не должен превращаться в кирпич.
    } catch (Throwable error) {
        getLogger().log(java.util.logging.Level.WARNING, "Кассета: плавка в печке не зарегистрировалась", error);
    }

    // Блок сладких ягод.
    sweetBerryBlock = new SweetBerryBlock(this, dataWriter);
    getServer().getPluginManager().registerEvents(sweetBerryBlock, this);

    // Сигарета: слушает клики сама, поэтому registerEvents внутри конструктора.
    cigarette = new Cigarette(this);

    // Напитки: рецепты, названия, цвета и модели — из settings/recipe-poilo.yml.
    // Итог пишем в журнал сразу: иначе опечатка в файле выглядит как «плагин не видит рецепт».
    getLogger().info(reloadDrinkRecipes());

    // Шейкер — инструмент для смешивания напитков и коктейлей.
    shaker = new Shaker(this);
    getServer().getPluginManager().registerEvents(shaker, this);
    shaker.registerRecipe();

    // Рюмка RP Engine: событие клика по поставленной модели, свой класс —
    // без RP Engine плагин молча работает дальше.
    shotGlass = new ShotGlass(this);
    shotGlass.register();

    // Бамбуковая бочка для брожения пиратского рома.
    bambooBarrel = new BambooBarrel(this);
    getServer().getPluginManager().registerEvents(bambooBarrel, this);

    // Опьянение: шкала, стадии и «шумные» эффекты (фантомные блоки, шатание, похмелье).
    new SmolkMovement(this);
    resin = new Resin(this);
    getServer().getPluginManager().registerEvents(resin, this);
    drunk = new DrunkManager(this);
    getServer().getPluginManager().registerEvents(drunk, this);
    drunk.start();
    // Миниигра особого предмета биома: вылавливается вместо обычной рыбы.
    specialCatch = new SpecialCatch(this, ancientJug, winterFishing);
    getServer().getPluginManager().registerEvents(specialCatch, this);

    profileManager = new ProfileManager(this, dataWriter);
    getServer().getPluginManager().registerEvents(profileManager, this);
    if (getCommand("profile") != null) {
        getCommand("profile").setExecutor(profileManager);
        getCommand("profile").setTabCompleter(profileManager);
    }

    getServer().getPluginManager().registerEvents(
            new SandwichListener(profileManager),
            this
    );

    constellationManager =
            new ConstellationManager(this, dataWriter, profileManager);
    profileManager.constellationMilestone(constellationManager::profileMedalEarnedAt);

    getServer().getPluginManager().registerEvents(
            constellationManager,
            this
    );

    if (getCommand("stars") != null) {
        getCommand("stars").setExecutor(
                constellationManager
        );
    }

    F8Command f8Command =
            new F8Command(
                    this,
                    diceRollListener,
                    flaskListener,
                    rollbackListener,
                    copperBlockListener,
                    caviarListener,
                    winterFishing,
                    ancientJug,
                    petManager,
                    crownPet,
                    apvsh
            );

    getServer().getPluginManager().registerEvents(
            f8Command,
            this
    );

    if (getCommand("f8") != null) {
        getCommand("f8").setExecutor(
                f8Command
        );
        // Подсказки: что можно написать дальше, а не «вслепую».
        getCommand("f8").setTabCompleter(
                f8Command
        );
    }

    new BukkitRunnable() {
        @Override
        public void run() {
            petManager.tick();
            if (crownPet != null) crownPet.tick();
            if (chatBubble != null) chatBubble.tick();
            if (catBattleManager != null) catBattleManager.tick();
        }
    }.runTaskTimer(this, 0L, 1L);

    // Регистрируем обработчик команды /d20.
    // Без этого команда из plugin.yml не будет работать.
    if (getCommand("d20") != null) {
        getCommand("d20").setExecutor(
                diceRollListener
        );
    }

    getLogger().info(
            "AdaptationPlugin успешно запущен."
    );
}
    
    /** Медали профиля; до создания (ранние события) — null, вызывающие это учитывают. */
    ProfileManager profileManager() {
        return profileManager;
    }

    @Override
    public void onDisable() {
        if (voiceMusic != null) {
            voiceMusic.shutdown();
        }

        cleanupAll();

        if (diceRollListener != null) {
            diceRollListener.disable();
        }

        if (rollbackListener != null) {
            rollbackListener.disable();
        }

        if (flaskListener != null) {
            flaskListener.disable();
        }

        if (copperBlockListener != null) {
            copperBlockListener.disable();
        }

        if (constellationManager != null) {
            constellationManager.disable();
        }
        if (profileManager != null) {
            profileManager.disable();
        }
        if (winterFishing != null) {
            winterFishing.disable();
        }
        if (specialCatch != null) {
            specialCatch.disable();
        }
        if (ancientJug != null) {
            ancientJug.disable();
        }
        if (petManager != null) {
            petManager.stopAll();
        }
        if (crownPet != null) {
            crownPet.stopAll();
        }
        if (chatBubble != null) {
            chatBubble.stopAll();
        }
        if (catBattleManager != null) {
            catBattleManager.disable();
        }
        if (apvsh != null) {
            apvsh.disable();
        }
        if (sweetBerryBlock != null) {
            sweetBerryBlock.disable();
        }
        if (cigarette != null) {
            cigarette.disable();
        }
        if (coralCare != null) {
            coralCare.flush();
        }
        if (cassetteCatalog != null) {
            cassetteCatalog.flush();
        }
        if (musicSongs != null) {
            musicSongs.flush();
        }
        if (drunk != null) {
            // Опьянение: убрать лужи из мира и сохранить шкалы на диск.
            drunk.stop();
        }
        if (dataWriter != null) {
            dataWriter.close();
        }
    }

    /**
     * Перечитать settings/*.yml и настройки подсистем (/f8 reload).
     * Настройки миниигры и кувшина читаются на ходу, поэтому им reload не нужен;
     * созвездия и зацеп изморози держат копию настроек в памяти — их просим перечитаться.
     * Префиксы, косметика и паки живут в своих файлах, поэтому их тоже перечитываем:
     * без этого правки YAML и новые файлы до перезапуска не доходили.
     * Шанс дуэлей диких котов также применяется здесь.
     */
    /** Посуда RP Engine: нужна /f8 rp и шейкеру. */
    ShotGlass shotGlass() {
        return shotGlass;
    }

    /**
     * Настройки плагина — одно дерево из файлов {@code settings/*.yml}.
     *
     * <p>Код по-прежнему спрашивает {@code getConfig().getInt("pets.speech.player-scale")}:
     * пути те же, что были в прежнем общем config.yml, но искать их по одному файлу на двести строк
     * больше не нужно. Файлы склеиваются в {@link PluginSettings}.
     */
    @Override
    public FileConfiguration getConfig() {
        return settings.current();
    }

    /** Перечитать {@code settings/} целиком. Так делает /f8 reload и /stars reload. */
    @Override
    public void reloadConfig() {
        settings.reload();
    }

    /**
     * Перезапись настроек из памяти не нужна: файлы ведёт {@link ConfigSync}, а обычное
     * сохранение Bukkit потеряло бы все комментарии.
     */
    @Override
    public void saveConfig() {
        // намеренно пусто
    }

    /**
     * Напитки из {@code settings/recipe-poilo.yml}: рецепты шейкера, бочка и подсказки.
     * Файл копируется из комплекта при первом запуске, дальше живёт сам.
     *
     * <p>Ошибка в файле не снимает напитки: остаются прежние, а причина уходит в журнал.
     */
    public String reloadDrinkRecipes() {
        // Сначала выдержка: бочковому напитку нужен свой блок в napitki.yml, иначе он
        // не создаётся вовсе (см. DrinkRecipes#requireBarrelProfiles).
        String barrel = reloadBarrelDrinks();
        String drinks = reloadDrinkCatalog();
        return drinks + " " + barrel;
    }

    /** Напитки из {@code settings/recipe-poilo.yml}: рецепты, названия, цвета, модели. */
    private String reloadDrinkCatalog() {
        Path path = Layout.settings(this, "recipe-poilo.yml");
        if (!Files.exists(path)) {
            saveResource("settings/recipe-poilo.yml", false);
            getLogger().info("Создан файл напитков: " + path);
        }
        try {
            DrinkRecipes next = DrinkRecipes.load(path);
            // Если napitki.yml прочитался, требуем для каждого бочкового напитка свой блок:
            // без него нет ни сроков, ни качеств, ни крепости — значит, нет и напитка.
            if (lastBarrelError == null) {
                next = next.requireBarrelProfiles(BarrelDrinks.current().ids());
            }
            DrinkRecipes.install(next);
            lastDrinkError = null;
            // Напиток с ошибкой не отменяет остальные, но в журнале должно быть видно,
            // какой именно пропущен и почему.
            for (String problem : next.problems()) {
                getLogger().warning("settings/recipe-poilo.yml: " + problem);
            }
            String skipped = next.problems().isEmpty()
                    ? ""
                    : " Пропущено напитков: " + next.problems().size() + " (разбор: /f8 drinks).";
            return "Напитки: " + next.size() + " (шейкер: " + next.shakerDrinks().size()
                    + ", бочка: " + next.barrelDrinks().size() + "), файл " + path + "." + skipped;
        } catch (Exception ex) {
            lastDrinkError = ex.getMessage();
            getLogger().log(java.util.logging.Level.WARNING,
                    "Ошибка settings/recipe-poilo.yml; остаются прежние напитки (" + ex.getMessage() + ")", ex);
            return "§cНапитки НЕ перечитаны: ошибка в settings/recipe-poilo.yml — " + ex.getMessage()
                    + " (подробности в журнале, разбор: /f8 drinks).";
        }
    }

    /**
     * Бочковые напитки из {@code data/napitki/napitki.yml}: сколько варится, сколько лет
     * до какого качества и что написано в подсказке. Файл кладётся из комплекта при первом
     * запуске, дальше живёт сам — плагин его не перезаписывает.
     */
    private String reloadBarrelDrinks() {
        Path path = Layout.data(this, BarrelDrinks.FILE);
        if (!Files.exists(path)) {
            saveResource("data/" + BarrelDrinks.FILE, false);
            getLogger().info("Создан файл бочковых напитков: " + path);
        }
        try {
            BarrelDrinks.install(BarrelDrinks.load(path));
            lastBarrelError = null;
            return "Выдержка: файл " + path + ".";
        } catch (Exception ex) {
            lastBarrelError = ex.getMessage();
            getLogger().log(java.util.logging.Level.WARNING,
                    "Ошибка data/" + BarrelDrinks.FILE + "; остаются прежние сроки и качества ("
                            + ex.getMessage() + ")", ex);
            return "§cСроки выдержки НЕ перечитаны: ошибка в data/" + BarrelDrinks.FILE + " — "
                    + ex.getMessage() + " (подробности в журнале, разбор: /f8 drinks).";
        }
    }

    /** Ошибка settings/recipe-poilo.yml при последнем чтении; null — файл прочитан. */
    public String lastDrinkError() {
        return lastDrinkError;
    }

    /** Ошибка data/napitki/napitki.yml при последнем чтении; null — файл прочитан. */
    public String lastBarrelError() {
        return lastBarrelError;
    }

    public String reloadPluginSettings() {
        if (musicPack != null) {
            musicPack.reload();
        }
        ConfigSync.sync(this);   // /f8 reload тоже доводит файлы до полного вида
        reloadConfig();
        String drinkSummary = null;
        if (shaker != null) {
            // Рецепты напитков: settings/recipe-poilo.yml и data/napitki/napitki.yml.
            drinkSummary = reloadDrinkRecipes();
        }
        if (constellationManager != null) {
            constellationManager.reloadSettings();
        }
        if (winterFishing != null) {
            winterFishing.reloadSettings();
        }
        if (bambooBarrel != null) {
            bambooBarrel.reloadSettings();
        }
        if (drunk != null) {
            // Опьянение: settings/drunk.yml (шкала, затухание, тошнота).
            drunk.loadSettings();
            resin.reload();
        }
        if (shotGlass != null) {
            // Список рюмок: shaker.glass-models.
            shotGlass.reloadSettings();
        }
        if (catBattleManager != null) {
            catBattleManager.reloadSettings();
        }
        if (copperBlockListener != null) {
            // Время окисления медного нотного блока.
            copperBlockListener.reloadSettings();
        }
        if (petManager != null) {
            petManager.reloadSettings();
        }
        if (crownPet != null) {
            crownPet.reloadSettings();
        }
        if (chatBubble != null) {
            chatBubble.reloadSettings();
        }
        List<String> summaries = new ArrayList<>();
        if (drinkSummary != null && !drinkSummary.isBlank()) {
            summaries.add(drinkSummary);
        }
        if (profileManager != null) {
            summaries.add(profileManager.reloadPrefixes());
            // Косметика живёт в отдельных YAML: /f8 reload тоже обязан
            // перечитать их и заметить новые файлы без рестарта.
            summaries.add(profileManager.reloadCosmetics());
        }
        if (catBattleManager != null) summaries.add(catBattleManager.describe());
        if (crownPet != null) summaries.add(crownPet.describe());
        if (specialCatch != null && !specialCatch.describe().isBlank()) summaries.add(specialCatch.describe());
        summaries.removeIf(String::isBlank);
        return String.join("\n", summaries);
    }

    public void breakAdaptation(Player player) {
        if (player == null) {
            return;
        }

        UUID uuid = player.getUniqueId();

        if (!activeAdaptations.containsKey(uuid)) {
            return;
        }

        cancelTimer(uuid);
        removeBossBar(uuid);

        activeAdaptations.remove(uuid);
        superAdaptations.remove(uuid);
        superDamageCounters.remove(uuid);
        damageCounters.remove(uuid);
        activeTimesLeft.remove(uuid);
        activeMaxTimes.remove(uuid);

        int cooldown = getConfig().getInt(
                "settings.cooldown-super",
                4
        );

        cooldownEndTimes.put(
                uuid,
                System.currentTimeMillis() + cooldown * 1000L
        );

        player.getWorld().playSound(
                player.getLocation(),
                Sound.BLOCK_GLASS_BREAK,
                1.0f,
                0.8f
        );

        player.getWorld().spawnParticle(
                Particle.SMOKE,
                player.getLocation().add(0, 1, 0),
                10,
                0.2,
                0.3,
                0.2,
                0.05
        );
    }

    private boolean hasAdaptationLore(ItemStack item) {
        if (item == null ||
                item.getType() == Material.AIR ||
                !item.hasItemMeta()) {
            return false;
        }

        ItemMeta meta = item.getItemMeta();

        if (meta == null || !meta.hasLore()) {
            return false;
        }

        for (String line : meta.getLore()) {
            String clean = ChatColor.stripColor(line).trim();

            if (clean.startsWith("Адаптация")) {
                return true;
            }
        }

        return false;
    }

    private boolean hasD20Lore(ItemStack item) {
        if (item == null ||
                item.getType() == Material.AIR ||
                !item.hasItemMeta()) {
            return false;
        }

        ItemMeta meta = item.getItemMeta();

        if (meta == null || !meta.hasLore()) {
            return false;
        }

        for (String line : meta.getLore()) {
            String clean = ChatColor.stripColor(line).trim();

            if (clean.equals("Бросок I")) {
                return true;
            }
        }

        return false;
    }

    private int getAdaptationLevel(ItemStack item) {
        if (item == null || !item.hasItemMeta()) {
            return 0;
        }
        ItemMeta meta = item.getItemMeta();
        if (meta == null || !meta.hasLore()) {
            return 0;
        }
        for (String line : meta.getLore()) {
            String clean = ChatColor.stripColor(line).trim();

            if (clean.contains("Адаптация III")) {
                return 3;
            }

            if (clean.contains("Адаптация II")) {
                return 2;
            }

            if (clean.contains("Адаптация I")) {
                return 1;
            }
        }

        return 0;
    }

    private void addAdaptationToItem(ItemStack item, int level) {
        if (item == null) {
            return;
        }

        ItemMeta meta = item.getItemMeta();

        if (meta == null) {
            return;
        }

        List<String> lore = meta.hasLore()
                ? new ArrayList<>(meta.getLore())
                : new ArrayList<>();

        lore.removeIf(line ->
                ChatColor.stripColor(line)
                        .trim()
                        .startsWith("Адаптация")
        );

        String strLvl =
                level == 1 ? "I" :
                level == 2 ? "II" : "III";

        lore.add("§dАдаптация " + strLvl);

        meta.setLore(lore);
        meta.setEnchantmentGlintOverride(true);

        item.setItemMeta(meta);
    }

    private boolean isArmorItem(Material material) {
        String name = material.name();

        return name.contains("HELMET") ||
               name.contains("CHESTPLATE") ||
               name.contains("LEGGINGS") ||
               name.contains("BOOTS");
    }

    @EventHandler
    public void refreshDeviceNames(PlayerJoinEvent event) {
        for (ItemStack item : event.getPlayer().getInventory().getContents()) {
            if (item == null || !item.hasItemMeta()) continue;
            String title = copperBlockListener.copperItemTitle(item);
            if (title == null && apvsh.isApvshItem(item)) title = "АПВШ";
            boolean shaker = Shaker.isShaker(item);
            if (shaker) title = "Шейкер";
            if (title == null) continue;
            var meta = item.getItemMeta();
            meta.itemName(net.kyori.adventure.text.Component.text(title, net.kyori.adventure.text.format.NamedTextColor.WHITE)
                    .decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false));
            if (!shaker) meta.lore(null);
            item.setItemMeta(meta);
        }
    }

    /**
     * Своя музыка слышна только с нашим паком, поэтому при входе выдаём актуальный
     * адрес из settings/music.yml. Пусто — сервер раздаёт пак сам (server.properties).
     */
    @EventHandler
    public void onJoinResourcePack(PlayerJoinEvent event) {
        if (musicPack == null) return;
        String url = musicPack.url();
        if (url.isEmpty()) return;
        Player player = event.getPlayer();
        getServer().getScheduler().runTaskLater(this, () -> {
            if (player.isOnline()) player.setResourcePack(url);
        }, 20L);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onAnvilPrepare(PrepareAnvilEvent event) {

        AnvilInventory inv = event.getInventory();

        ItemStack left = inv.getItem(0);
        ItemStack right = inv.getItem(1);

        if (left == null || right == null) {
            return;
        }

        boolean leftAdaptation = hasAdaptationLore(left);
        boolean rightAdaptation = hasAdaptationLore(right);

        boolean leftD20 = hasD20Lore(left);
        boolean rightD20 = hasD20Lore(right);

        if ((leftAdaptation && rightD20) ||
                (leftD20 && rightAdaptation)) {

            event.setResult(null);
            return;
        }

        if (!leftAdaptation && !rightAdaptation) {
            return;
        }

        boolean isArmor = isArmorItem(left.getType());
        boolean isBook = left.getType() == Material.ENCHANTED_BOOK;

        if (!isArmor && !isBook) {
            event.setResult(null);
            return;
        }

        ItemStack result = event.getResult();

        if (result == null || result.getType() == Material.AIR) {
            result = left.clone();
        }

        if (right.getType() == Material.ENCHANTED_BOOK &&
                rightAdaptation &&
                isArmor) {

            int bookLevel = getAdaptationLevel(right);
            int currentLevel = getAdaptationLevel(left);

            if (currentLevel > 0) {

                if (currentLevel == bookLevel &&
                        currentLevel < 3) {

                    addAdaptationToItem(
                            result,
                            currentLevel + 1
                    );

                    event.setResult(result);

                    try {
                        inv.setRepairCost(5);
                    } catch (Exception ignored) {
                    }

                    return;
                }

                event.setResult(null);
                return;

            } else {

                addAdaptationToItem(result, bookLevel);

                event.setResult(result);

                try {
                    inv.setRepairCost(5);
                } catch (Exception ignored) {
                }

                return;
            }
        }

        if (left.getType() == Material.ENCHANTED_BOOK &&
                right.getType() == Material.ENCHANTED_BOOK &&
                leftAdaptation &&
                rightAdaptation) {

            int leftLevel = getAdaptationLevel(left);
            int rightLevel = getAdaptationLevel(right);

            if (leftLevel == rightLevel &&
                    leftLevel < 3) {

                ItemStack newBook = left.clone();

                addAdaptationToItem(
                        newBook,
                        leftLevel + 1
                );

                event.setResult(newBook);

                try {
                    inv.setRepairCost(5);
                } catch (Exception ignored) {
                }

                return;
            }

            event.setResult(null);
            return;
        }

        event.setResult(null);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlayerDamage(EntityDamageEvent event) {

        if (!(event.getEntity() instanceof Player) || event.getDamage() <= 0.0) {
            return;
        }

        Player player = (Player) event.getEntity();
        UUID uuid = player.getUniqueId();

        /*
         * Если адаптация уже активна,
         * сначала применяем её защиту.
         */
        if (activeAdaptations.containsKey(uuid)) {
            applyAdaptationEffects(
                    player,
                    event,
                    uuid
            );

            return;
        }

        /*
         * Во время cooldown новые адаптации
         * не набираются.
         */
        if (cooldownEndTimes.containsKey(uuid)) {

            if (System.currentTimeMillis() <
                    cooldownEndTimes.get(uuid)) {

                return;

            } else {

                cooldownEndTimes.remove(uuid);
            }
        }

        int totalLevel = 0;
        int pieceCount = 0;

        for (ItemStack armor :
                player.getInventory().getArmorContents()) {

            int level = getAdaptationLevel(armor);

            if (level > 0) {
                totalLevel += level;
                pieceCount++;
            }
        }

        if (pieceCount == 0) {
            return;
        }

        String type = getDamageType(event.getCause());

        if (type.equals("IGNORE")) {
            return;
        }

        if (!tryCountAdaptationHit(uuid, type, event.getCause())) {
            return;
        }

        double average =
                (double) totalLevel / pieceCount;

        int requiredHits;

        if (average > 2.0) {

            requiredHits =
                    getConfig().getInt(
                            "settings.required-hits.lvl3",
                            6
                    );

        } else if (average > 1.0) {

            requiredHits =
                    getConfig().getInt(
                            "settings.required-hits.lvl2",
                            8
                    );

        } else {

            requiredHits =
                    getConfig().getInt(
                            "settings.required-hits.lvl1",
                            10
                    );
        }

        damageCounters.putIfAbsent(
                uuid,
                new HashMap<>()
        );

        Map<String, Integer> counters =
                damageCounters.get(uuid);

        int hits =
                counters.getOrDefault(type, 0) + 1;

        counters.put(type, hits);

        if (hits >= requiredHits) {
            activateNormal(player, type);
        }
    }

    private void applyAdaptationEffects(
            Player player,
            EntityDamageEvent event,
            UUID uuid
    ) {

        String activeType =
                activeAdaptations.get(uuid);

        if (activeType == null) {
            return;
        }

        String damageType =
                getDamageType(event.getCause());

        if (damageType.equals("IGNORE")) {
            return;
        }

        int pieceCount = 0;

        for (ItemStack armor :
                player.getInventory().getArmorContents()) {

            if (getAdaptationLevel(armor) > 0) {
                pieceCount++;
            }
        }

        if (pieceCount == 0) {
            return;
        }

        if (damageType.equals(activeType)) {
            boolean superMode = superAdaptations.getOrDefault(uuid, false);
            double protection = getConfig().getDouble(
                    superMode ? "settings.super-protection-per-piece" : "settings.normal-protection-per-piece",
                    superMode ? 0.125 : 0.075
            );

            // Защита работает на КАЖДЫЙ удар, даже когда он не засчитывается
            // для продления/повышения. Интервал не должен выключать защиту.
            event.setDamage(event.getDamage() * Math.max(0.0, 1.0 - pieceCount * protection));

            double current = activeTimesLeft.getOrDefault(uuid, 0.0);
            if (current <= 0.0 || !tryCountAdaptationHit(uuid, damageType, event.getCause())) {
                return;
            }

            spawnAdaptationParticles(player, damageType);

            double max = activeMaxTimes.getOrDefault(uuid, superMode ? 40.0 : 100.0);
            double bonus = getConfig().getDouble(
                    superMode ? "settings.hit-bonus-super" : "settings.hit-bonus-normal",
                    superMode ? 0.4 : 0.2
            );
            if (Double.isFinite(bonus) && bonus > 0.0) {
                activeTimesLeft.put(uuid, Math.min(max, current + bonus * 10.0));
            }

            if (!superMode) {
                Map<String, Integer> counters = superDamageCounters.computeIfAbsent(
                        uuid, id -> new HashMap<>()
                );
                int hits = counters.merge(damageType, 1, Integer::sum);
                int required = Math.max(1, getConfig().getInt("settings.required-super-hits", 8));
                if (hits >= required) {
                    activateSuper(player, damageType);
                }
            }

        } else {

            /*
             * Неподходящий тип урона:
             * увеличенный урон.
             */
            double penalty;

            if (superAdaptations.getOrDefault(
                    uuid,
                    false
            )) {

                penalty =
                        getConfig().getDouble(
                                "settings.super-penalty-per-piece",
                                0.125
                        );

            } else {

                penalty =
                        getConfig().getDouble(
                                "settings.penalty-per-piece",
                                0.10
                        );
            }

            event.setDamage(
                    event.getDamage() *
                    (1.0 + pieceCount * penalty)
            );

            player.getWorld().spawnParticle(
                    Particle.SMOKE,
                    player.getLocation().add(0, 1, 0),
                    5,
                    0.2,
                    0.3,
                    0.2,
                    0.05
            );
        }
    }

    private boolean tryCountAdaptationHit(UUID uuid, String type, DamageCause cause) {
        boolean environment = isEnvironmentalCause(cause);
        long fallback = environment ? 2000L : 450L;
        long interval = getConfig().getLong(
                environment ? "settings.damage-interval-environment-ms" : "settings.damage-interval-normal-ms",
                fallback
        );
        if (interval <= 0) {
            interval = fallback;
        }

        // Не сбрасываем лимитер при переходе обычная -> повышенная адаптация:
        // иначе один поток событий сможет обойти интервал на границе фаз.
        return damageHitLimiter.tryAcquire(uuid, type, Bukkit.getCurrentTick(), interval);
    }

    private void spawnAdaptationParticles(
            Player player,
            String type
    ) {

        Particle.DustOptions dust;

        switch (type) {

            case "MELEE":
                dust = meleeDust;
                break;

            case "RANGED":
                dust = rangedDust;
                break;

            case "MAGIC":
                dust = magicDust;
                break;

            default:
                return;
        }

        player.getWorld().spawnParticle(
                Particle.DUST,
                player.getLocation().add(0, 1, 0),
                6,
                0.3,
                0.4,
                0.3,
                0.0,
                dust
        );
    }

    private void activateNormal(
            Player player,
            String type
    ) {

        UUID uuid = player.getUniqueId();

        cleanupPlayerData(
                uuid,
                true
        );

        activeAdaptations.put(
                uuid,
                type
        );

        superAdaptations.remove(uuid);

        damageCounters.remove(uuid);
        superDamageCounters.remove(uuid);

        playBell(
                player,
                0.9f,
                20L
        );

        String typeText =
                type.equals("MELEE")
                        ? "БЛИЖ. УРОН!"
                        : type.equals("RANGED")
                        ? "СНАРЯДАМ!"
                        : "МАГИИ!";

        ChatColor color =
                type.equals("MELEE")
                        ? ChatColor.RED
                        : type.equals("RANGED")
                        ? ChatColor.GREEN
                        : ChatColor.LIGHT_PURPLE;

        String title =
                ChatColor.WHITE +
                "" +
                ChatColor.BOLD +
                "АДАПТАЦИЯ К: " +
                color +
                ChatColor.BOLD +
                typeText;

        BarColor barColor =
                type.equals("MELEE")
                        ? BarColor.RED
                        : type.equals("RANGED")
                        ? BarColor.GREEN
                        : BarColor.PURPLE;

        int duration =
                getConfig().getInt(
                        "settings.duration-normal",
                        10
                );

        createBossBarTimer(
                player,
                title,
                barColor,
                duration,
                false
        );
    }

    private void activateSuper(
            Player player,
            String type
    ) {

        UUID uuid = player.getUniqueId();

        cleanupPlayerData(
                uuid,
                true
        );

        /*
         * КРИТИЧЕСКОЕ ИСПРАВЛЕНИЕ:
         *
         * раньше здесь сохранялся только boolean
         * superAdaptations, но НЕ type.
         *
         * Поэтому applyAdaptationEffects()
         * не знала, к какому типу урона
         * относится повышенная адаптация.
         */
        activeAdaptations.put(
                uuid,
                type
        );

        superAdaptations.put(
                uuid,
                true
        );

        damageCounters.remove(uuid);
        superDamageCounters.remove(uuid);

        player.addPotionEffect(
                new org.bukkit.potion.PotionEffect(
                        org.bukkit.potion.PotionEffectType.ABSORPTION,
                        160,
                        1,
                        false,
                        false,
                        true
                )
        );

        playBell(
                player,
                1.4f,
                15L
        );

        String typeText =
                type.equals("MELEE")
                        ? "БЛИЖ. УРОН!"
                        : type.equals("RANGED")
                        ? "СНАРЯДАМ!"
                        : "МАГИИ!";

        ChatColor color =
                type.equals("MELEE")
                        ? ChatColor.DARK_RED
                        : type.equals("RANGED")
                        ? ChatColor.DARK_GREEN
                        : ChatColor.DARK_PURPLE;

        String title =
                ChatColor.WHITE +
                "" +
                ChatColor.UNDERLINE +
                ChatColor.BOLD +
                "ПОВЫШ. АДАПТАЦИЯ К: " +
                color +
                ChatColor.UNDERLINE +
                ChatColor.BOLD +
                typeText;

        BarColor barColor =
                type.equals("MELEE")
                        ? BarColor.RED
                        : type.equals("RANGED")
                        ? BarColor.GREEN
                        : BarColor.PURPLE;

        int duration =
                getConfig().getInt(
                        "settings.duration-super",
                        4
                );

        createBossBarTimer(
                player,
                title,
                barColor,
                duration,
                true
        );
    }

    private void createBossBarTimer(
            Player player,
            String message,
            BarColor color,
            int seconds,
            boolean superMode
    ) {

        UUID uuid = player.getUniqueId();

        BossBar bossBar =
                Bukkit.createBossBar(
                        superMode ? "§6§l" + message : message,
                        color,
                        BarStyle.SOLID
                );

        bossBar.addPlayer(player);

        activeBossBars.put(
                uuid,
                bossBar
        );

        double totalTime =
                seconds * 10.0;

        activeTimesLeft.put(
                uuid,
                totalTime
        );

        activeMaxTimes.put(
                uuid,
                totalTime
        );

        BukkitTask task =
                new BukkitRunnable() {

                    boolean cooldown = false;
                    double cooldownMax = totalTime;

                    @Override
                    public void run() {

                        Player p =
                                Bukkit.getPlayer(uuid);

                        Double time =
                                activeTimesLeft.get(uuid);

                        if (p == null ||
                                !p.isOnline() ||
                                time == null) {

                            cleanupPlayerData(
                                    uuid,
                                    false
                            );

                            cancel();
                            return;
                        }

                        if (!cooldown &&
                                time <= 0) {

                            activeAdaptations.remove(uuid);
                            superAdaptations.remove(uuid);
                            superDamageCounters.remove(uuid);
                            damageCounters.remove(uuid);

                            int cooldownSeconds =
                                    superMode
                                            ? getConfig().getInt(
                                                    "settings.cooldown-super",
                                                    4
                                            )
                                            : getConfig().getInt(
                                                    "settings.cooldown-normal",
                                                    4
                                            );

                            cooldownEndTimes.put(
                                    uuid,
                                    System.currentTimeMillis()
                                            + cooldownSeconds * 1000L
                            );

                            double cooldownTime =
                                    cooldownSeconds * 10.0;

                            activeTimesLeft.put(
                                    uuid,
                                    cooldownTime
                            );

                            cooldownMax =
                                    cooldownTime;

                            cooldown = true;

                            p.getWorld().playSound(
                                    p.getLocation(),
                                    Sound.BLOCK_GLASS_BREAK,
                                    1.0f,
                                    0.8f
                            );

                            p.getWorld().spawnParticle(
                                    Particle.SMOKE,
                                    p.getLocation().add(0, 1, 0),
                                    10,
                                    0.2,
                                    0.3,
                                    0.2,
                                    0.05
                            );

                            bossBar.setTitle(
                                    "§7§lПЕРЕЗАРЯДКА"
                            );

                            bossBar.setColor(
                                    BarColor.WHITE
                            );

                            bossBar.setProgress(1.0);

                            return;
                        }

                        if (cooldown) {

                            time -= 1.0;

                            activeTimesLeft.put(
                                    uuid,
                                    time
                            );

                            double progress =
                                    Math.max(
                                            0.0,
                                            time / cooldownMax
                                    );

                            bossBar.setProgress(
                                    Math.min(
                                            1.0,
                                            progress
                                    )
                            );

                            if (time <= 0) {

                                activeTimesLeft.remove(uuid);
                                activeMaxTimes.remove(uuid);
                                cooldownEndTimes.remove(uuid);

                                bossBar.removeAll();
                                activeBossBars.remove(uuid);
                                activeTimers.remove(uuid);

                                cancel();
                            }

                            return;
                        }

                        /*
                         * Таймер адаптации.
                         *
                         * 1 единица = 0.1 секунды.
                         *
                         * Задача запускается каждые 2 тика
                         * = каждые 0.1 секунды.
                         */
                        time -= 1.0;

                        activeTimesLeft.put(
                                uuid,
                                time
                        );

                        double max =
                                activeMaxTimes.getOrDefault(
                                        uuid,
                                        totalTime
                                );

                        double progress =
                                Math.max(
                                        0.0,
                                        time / max
                                );

                        bossBar.setProgress(
                                Math.min(
                                        1.0,
                                        progress
                                )
                        );

                        // Заголовок постоянен: задаём при создании и при
                        // переходе в cooldown, не пересобираем его 10 раз/сек.
                    }

                }.runTaskTimer(
                        this,
                        0L,
                        2L
                );

        activeTimers.put(
                uuid,
                task
        );
    }

    private void playBell(
            Player player,
            float pitch,
            long delay
    ) {

        for (int i = 0; i < 3; i++) {

            final int index = i;

            Bukkit.getScheduler().runTaskLater(
                    this,
                    () -> {

                        if (player.isOnline()) {

                            player.getWorld().playSound(
                                    player.getLocation(),
                                    Sound.BLOCK_BELL_USE,
                                    1.0f,
                                    pitch + index * 0.1f
                            );
                        }

                    },
                    delay * i
            );
        }
    }

    private void cancelTimer(UUID uuid) {

        BukkitTask task =
                activeTimers.remove(uuid);

        if (task != null) {
            task.cancel();
        }
    }

    private void removeBossBar(UUID uuid) {

        BossBar bar =
                activeBossBars.remove(uuid);

        if (bar != null) {
            bar.removeAll();
        }
    }

    private void cleanupPlayerData(
            UUID uuid,
            boolean keepCooldown
    ) {

        cancelTimer(uuid);
        removeBossBar(uuid);

        activeTimesLeft.remove(uuid);
        activeMaxTimes.remove(uuid);

        if (!keepCooldown) {
            cooldownEndTimes.remove(uuid);
        }
    }

    private void cleanupAll() {

        for (UUID uuid :
                new ArrayList<>(activeTimers.keySet())) {

            cancelTimer(uuid);
        }

        for (BossBar bar :
                activeBossBars.values()) {

            bar.removeAll();
        }

        activeBossBars.clear();

        activeTimesLeft.clear();
        activeMaxTimes.clear();

        activeAdaptations.clear();
        superAdaptations.clear();

        damageCounters.clear();
        superDamageCounters.clear();

        cooldownEndTimes.clear();
        damageHitLimiter.clear();
    }

    private String getDamageType(DamageCause cause) {

        switch (cause) {

            case ENTITY_ATTACK:
            case ENTITY_SWEEP_ATTACK:
                return "MELEE";

            // Огонь и удушье приписаны к ближнему урону.
            case FIRE:
            case FIRE_TICK:
            case LAVA:
            case HOT_FLOOR:
            case CAMPFIRE:
            case SUFFOCATION:
            case DROWNING:
            case FREEZE:
            case CRAMMING:
            case DRYOUT:
                return "MELEE";

            case PROJECTILE:
                return "RANGED";

            case MAGIC:
            case POISON:
            case WITHER:
            case DRAGON_BREATH:
            case THORNS:
                return "MAGIC";

            default:
                return "IGNORE";
        }
    }

    private boolean isEnvironmentalCause(DamageCause cause) {

        switch (cause) {

            case FIRE:
            case FIRE_TICK:
            case LAVA:
            case HOT_FLOOR:
            case CAMPFIRE:
            case SUFFOCATION:
            case DROWNING:
            case FREEZE:
            case CRAMMING:
            case DRYOUT:
                return true;

            default:
                return false;
        }
    }

    public void disableDiceRollListener() {

        if (diceRollListener != null) {
            diceRollListener.disable();
        }
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {

        UUID uuid =
                event.getPlayer().getUniqueId();

        cleanupPlayerData(
                uuid,
                false
        );

        activeAdaptations.remove(uuid);
        superAdaptations.remove(uuid);

        damageCounters.remove(uuid);
        superDamageCounters.remove(uuid);

        damageHitLimiter.remove(uuid);
    }

    /** Каталог своей музыки; {@code null}, если он не поднялся. */
    public MusicSongs musicSongs() {
        return musicSongs;
    }

    /** Настройки музыки и ресурспака; {@code null}, если не поднялись. */
    public MusicPack musicPack() {
        return musicPack;
    }

    /** Музыка через голосовой чат; {@code null} — не подключена. */
    public VoiceMusic voiceMusic() {
        return voiceMusic;
    }

    public Apvsh getApvsh() {
        return apvsh;
    }

    public SweetBerryBlock getSweetBerryBlock() {
        return sweetBerryBlock;
    }

    public Shaker getShaker() {
        return shaker;
    }
}
