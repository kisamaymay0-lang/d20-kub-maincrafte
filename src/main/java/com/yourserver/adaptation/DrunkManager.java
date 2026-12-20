package com.yourserver.adaptation;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.entity.Pose;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerBedLeaveEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Опьянение: невидимая шкала у каждого игрока и всё, что с ней происходит.
 *
 * <h2>Как устроено</h2>
 *
 * <ul>
 *   <li>Каждый глоток алкоголя из бочки добавляет столько единиц, сколько написано в
 *       {@code data/napitki/napitki.yml} для качества этого напитка
 *       ({@code drunk: {1: 4, …}});</li>
 *   <li>шкала сама падает: одна единица за {@code decay-ticks} тиков
 *       ({@code settings/drunk.yml}, по умолчанию 600 тиков = 30 секунд);</li>
 *   <li>стадия ({@link DrunkStage}) решает, что с игроком: баффы, тошнота, шатание,
 *       пьяная речь, приступы тошноты и отключка;</li>
 *   <li>сильно выпившему бывает плохо и потом — похмелье.</li>
 * </ul>
 *
 * <h2>Где живёт значение</h2>
 *
 * В памяти и в {@code data/drunk.yml}: пишется при выходе игрока, раз в минуту и при
 * выключении плагина. Смерть обнуляет шкалу, сон — тоже (но с похмельем, если спал
 * сильно пьяным).
 *
 * <h2>Почему не «как в Brewery»</h2>
 *
 * Там шкала 0…100 и десять уровней, которые в основном выдают зелья. Здесь стадии
 * событийные: приступ тошноты с фантомными блоками и лужами, шатание, пьяная речь,
 * двоение в глазах, отключка и похмелье. А сила напитка зависит от качества выдержки,
 * то есть от того, сколько лет он стоял в бочке.
 */
final class DrunkManager implements Listener {

    /** Файл с показателями: {@code data/drunk.yml}. */
    static final String FILE = "drunk.yml";

    // Длительности отключки и похмелья живут в settings/drunk.yml
    // (blackout-*, hangover-seconds), см. {@link DrunkSettings}.
    /** Баффы, которые выдаём мы сами, — их же и снимаем при смене стадии. */
    private static final PotionEffectType[] BOONS = {
            PotionEffectType.ABSORPTION,
            PotionEffectType.SPEED,
            PotionEffectType.LUCK,
            PotionEffectType.STRENGTH,
            PotionEffectType.RESISTANCE,
            PotionEffectType.REGENERATION,
            PotionEffectType.HASTE,
            PotionEffectType.JUMP_BOOST
    };
    /** Похмелье: длина берётся из settings/drunk.yml (hangover-seconds). */
    private int hangoverTicks() {
        return Math.max(1, settings.hangoverSeconds()) * 20;
    }
    /** Как часто освежаем зелья: раз в секунду, длительность — с запасом. */
    private static final int EFFECT_TICKS = 80;
    /** Прошлый менеджер — чтобы {@link #current()} пережил перезагрузку настроек. */
    private static volatile DrunkManager current;

    private final AdaptationPlugin plugin;
    private final Vomit vomit = new Vomit();
    private final Random random = new Random();
    private final Map<UUID, Integer> points = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> decayProgress = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> hangover = new ConcurrentHashMap<>();
    private final Map<UUID, Lie> lie = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> hold = new ConcurrentHashMap<>();
    private final Map<UUID, Sway> sway = new ConcurrentHashMap<>();
    private final Map<UUID, Set<PotionEffectType>> boons = new ConcurrentHashMap<>();

    private final Map<UUID, DrunkStage> lastStage = new ConcurrentHashMap<>();
    private final Path storePath;

    private final Map<UUID, Integer> nextFall = new ConcurrentHashMap<>();
    /** Тестовые поля «встать» из /f8 drunk minigame: игрок стоит, ничего не блокируется. */
    private final Map<UUID, Practice> practice = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> nextPuke = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> warnings = new ConcurrentHashMap<>();
    private static final String[] WARNINGS = {"ой-оййй…", "мннн-еее нехорошо…", "ща… погодите…",
            "ой… кажется, зря я ещё одну…", "м-мне бы воздуха…", "не-не… щас пройдёт…"};

    private static final class Sway {
        double phase;
        Vector lastStep;
        double heading;
        int steps;
    }

    private record Lie(int wakeTick, boolean blackout, GetUp round) {}

    /** Раунд для проверки: тик, конец которого закрывает поле сам. */
    private record Practice(GetUp round, int end) {}
    private final Map<UUID, Integer> toastTicks = new ConcurrentHashMap<>();
    private final Set<BukkitTask> meals = new HashSet<>();
    private BukkitTask recoveryTask;

    private void tickRecovery() {
        int now = Bukkit.getCurrentTick();
        lie.forEach((id, state) -> {
            if (state.blackout || now - state.wakeTick < 0) return;
            Player player = Bukkit.getPlayer(id);
            if (player == null || player.isDead()) return;
            var input = player.getCurrentInput();
            int keys = (input.isLeft() ? GetUp.A : 0) | (input.isRight() ? GetUp.D : 0)
                    | (input.isSneak() ? GetUp.SHIFT : 0);
            boolean completed = state.round.tick(keys);
            if (state.round.tone != null) {
                Sound note = switch (state.round.tone) {
                    case WIN -> Sound.BLOCK_NOTE_BLOCK_CHIME;
                    default -> Sound.BLOCK_NOTE_BLOCK_PLING;
                };
                player.playSound(player.getLocation(), note, SoundCategory.PLAYERS, .75f,
                        state.round.tone == GetUp.Tone.WIN ? 1.8f : .8f + state.round.dots() * .05f);
            }
            if (completed) {
                lie.remove(id);
                release(player, state);
                nextFall.put(id, now + 100);
            } else {
                player.showTitle(net.kyori.adventure.title.Title.title(state.round.prompt(), Component.empty(),
                        net.kyori.adventure.title.Title.Times.times(java.time.Duration.ZERO, java.time.Duration.ofMillis(400), java.time.Duration.ZERO)));
            }
        });
    }

    /** Тестовое поле: тик раз в серверный тик, поверх обычной игры. */
    private void tickPractice() {
        if (practice.isEmpty()) return;
        int now = Bukkit.getCurrentTick();
        practice.forEach((id, run) -> {
            Player player = Bukkit.getPlayer(id);
            if (player == null || player.isDead() || now - run.end() >= 0) {
                practice.remove(id);
                if (player != null && !player.isDead()) {
                    player.clearTitle();
                    player.sendActionBar(Component.text("Поле закрыто", NamedTextColor.GRAY));
                }
                return;
            }
            var input = player.getCurrentInput();
            int keys = (input.isLeft() ? GetUp.A : 0) | (input.isRight() ? GetUp.D : 0)
                    | (input.isSneak() ? GetUp.SHIFT : 0);
            boolean completed = run.round().tick(keys);
            if (run.round().tone != null) {
                Sound note = run.round().tone == GetUp.Tone.WIN ? Sound.BLOCK_NOTE_BLOCK_CHIME : Sound.BLOCK_NOTE_BLOCK_PLING;
                player.playSound(player.getLocation(), note, SoundCategory.PLAYERS, .75f,
                        run.round().tone == GetUp.Tone.WIN ? 1.8f : .8f + run.round().dots() * .05f);
            }
            if (completed) {
                practice.remove(id);
                player.clearTitle();
                player.sendMessage(Component.text("Поле «встать» пройдено", NamedTextColor.GREEN));
                return;
            }
            Component line = run.round().started() ? run.round().prompt()
                    : Component.text("Shift — начать", NamedTextColor.YELLOW);
            player.showTitle(net.kyori.adventure.title.Title.title(line, Component.empty(),
                    net.kyori.adventure.title.Title.Times.times(java.time.Duration.ZERO, java.time.Duration.ofMillis(400), java.time.Duration.ZERO)));
        });
    }

    private final Map<UUID, Location> ceilings = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> lastWarning = new ConcurrentHashMap<>();

    // The local client predicts a standing pose in open space. Give only that client
    // a low ceiling without placing anything in the world or obstructing other players.
    private void keepProne(Player player) {
        if (player.getPose() != Pose.SWIMMING || !ceilings.containsKey(player.getUniqueId())) player.setPose(Pose.SWIMMING, true);
        Location feet = player.getLocation();
        Location roof = feet.getBlock().getLocation();
        roof.setY(Math.ceil(feet.getY() + .60));
        UUID id = player.getUniqueId();
        Location old = ceilings.get(id);
        if (!roof.equals(old)) restoreCeiling(player);
        if (roof.getBlockY() >= player.getWorld().getMaxHeight() || !roof.getBlock().getType().isAir()) return;
        if (!roof.equals(old) || Bukkit.getCurrentTick() % 20 < 2) {
            player.sendBlockChange(roof, Material.BARRIER.createBlockData());
            ceilings.put(id, roof);
        }
    }

    private void restoreCeiling(Player player) {
        Location roof = ceilings.remove(player.getUniqueId());
        if (roof != null && player.getWorld().equals(roof.getWorld())
                && player.getWorld().isChunkLoaded(roof.getBlockX() >> 4, roof.getBlockZ() >> 4)) {
            player.sendBlockChange(roof, roof.getBlock().getBlockData());
        }
    }

    private DrunkSettings settings = DrunkSettings.defaults();
    private BukkitTask playersTask;
    private BukkitTask pukeTask;
    private BukkitTask swayTask;
    private BukkitTask saveTask;

    DrunkManager(AdaptationPlugin plugin) {
        this.plugin = plugin;
        this.storePath = Layout.data(plugin, FILE);
        loadSettings();
        loadStore();
        current = this;
    }

    /** Текущий менеджер (нужен профилю и команде). */
    static DrunkManager current() {
        return current;
    }

    // ===== ЧТЕНИЕ ДЛЯ ДРУГИХ КЛАССОВ =====

    /** Сколько единиц опьянения у игрока; 0 — трезв или менеджера ещё нет. */
    static int pointsOf(UUID id) {
        DrunkManager manager = current;
        return manager == null || id == null ? 0 : manager.points(id);
    }

    /** Размер шкалы для подсказок. */
    static int scaleOf() {
        DrunkManager manager = current;
        return manager == null ? DrunkStage.MAX_POINTS : manager.settings.scale();
    }

    /**
     * Строка для профиля: «Состояние: Шатает». Без единиц — шкала невидимая, цифры
     * видит только админ командой {@code /f8 drunk}.
     */
    static Component statusLine(int points) {
        DrunkStage stage = DrunkStage.of(points, scaleOf());
        if (stage == DrunkStage.SOBER) {
            return Component.text("Опьянение: трезв", NamedTextColor.GRAY)
                    .decoration(TextDecoration.ITALIC, false);
        }
        return Component.text("Состояние: " + stage.title(), colorOf(stage))
                .decoration(TextDecoration.ITALIC, false);
    }

    /** Цвет стадии — общий для профиля, команды и подсказок. */
    static TextColor colorOf(DrunkStage stage) {
        if (stage == null) return NamedTextColor.GRAY;
        return switch (stage) {
            case SOBER -> NamedTextColor.GRAY;
            case TIPSY -> NamedTextColor.GREEN;
            case TALKATIVE -> NamedTextColor.YELLOW;
            case SWAYING -> NamedTextColor.GOLD;
            case QUEASY -> NamedTextColor.RED;
            case WASTED, EDGE, REELING, LOST, COLLAPSING, RUINED, BLACKOUT -> NamedTextColor.DARK_RED;
        };
    }

    // ===== ЖИЗНЕННЫЙ ЦИКЛ =====

    /** Запустить тики: раз в секунду — игроки, каждые два тика — фантомные блоки. */
    void start() {
        if (playersTask != null) return;
        recoveryTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tickRecovery, 1L, 1L);
        Bukkit.getScheduler().runTaskTimer(plugin, this::tickPractice, 1L, 1L);
        playersTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tickPlayers, 20L, 20L);
        pukeTask = Bukkit.getScheduler().runTaskTimer(plugin, vomit::tick, 2L, 2L);
        // Покачивание считаем каждые два тика: так оно плавное, а не рывками.
        swayTask = Bukkit.getScheduler().runTaskTimer(plugin, this::swayTick, 2L, 2L);
        saveTask = Bukkit.getScheduler().runTaskTimer(plugin, this::save, 20L * 60L, 20L * 60L);
    }

    /** Остановить всё: убрать лужи и сохранить показатели. */
    void stop() {
        if (recoveryTask != null) recoveryTask.cancel();
        meals.forEach(BukkitTask::cancel);
        meals.clear();
        if (playersTask != null) playersTask.cancel();
        if (pukeTask != null) pukeTask.cancel();
        if (swayTask != null) swayTask.cancel();
        if (saveTask != null) saveTask.cancel();
        playersTask = null;
        pukeTask = null;
        swayTask = null;
        saveTask = null;
        for (Player player : Bukkit.getOnlinePlayers()) {
            Lie state = lie.remove(player.getUniqueId());
            if (state == null) continue;
            release(player, state);
        }
        vomit.restoreAll();
        save();
    }

    /** Перечитать {@code settings/drunk.yml}. */
    void loadSettings() {
        settings = DrunkSettings.parse(plugin.getConfig().getConfigurationSection("drunk"));
    }

    // ===== ШКАЛА =====

    int points(UUID id) {
        Integer value = points.get(id);
        return value == null ? 0 : value;
    }

    /** Ширина зелёной зоны «встать» в клетках. */
    int minigameZone() {
        return settings.minigameZone();
    }

    /** Сколько секунд нужно держать ползунок, 0 — как у стадии. */
    int minigameSeconds() {
        return settings.minigameSeconds();
    }

    /**
     * Тестовое поле «встать» для админа: раунд тикает поверх обычной игры, игрок
     * стоит и ходит как обычно — поза, движение и настройки не трогаются.
     *
     * @param zone    сколько клеток зелёной зоны, 2..25
     * @param seconds сколько секунд держать, 0 — цель худшей стадии
     */
    void startMinigame(Player player, int zone, int seconds) {
        practice.put(player.getUniqueId(), new Practice(
                new GetUp(DrunkStage.BLACKOUT, random, zone, seconds), Bukkit.getCurrentTick() + 20 * 120));
    }

    /** Закрыть тестовое поле досрочно. */
    void stopMinigame(Player player) {
        if (player == null) return;
        if (practice.remove(player.getUniqueId()) != null) player.clearTitle();
    }

    /** Размер шкалы из настроек — для команд и подсказок. */
    int scale() {
        return settings.scale();
    }

    /** Стадия игрока. */
    DrunkStage stage(Player player) {
        return DrunkStage.of(points(player.getUniqueId()), settings.scale());
    }

    /**
     * Добавить единицы: выпитая бутылочка, команда, отладка. Пока идёт «отключка»,
     * шкалу нельзя сбить ничем: ни едой, ни молоком, ни водой.
     */
    void add(Player player, int units) {
        if (player == null || units == 0 || player.getGameMode() == GameMode.SPECTATOR
                || settings.ignoreCreative() && player.getGameMode() == GameMode.CREATIVE) return;
        if (hold.containsKey(player.getUniqueId())) return;
        set(player, points(player.getUniqueId()) + units);
    }

    /** Поставить значение: с пересчётом стадии, отключкой и сообщением о смене. */
    void set(Player player, int value) {
        if (player == null) return;
        UUID id = player.getUniqueId();
        int scale = settings.scale();
        int next = Math.max(0, Math.min(scale, value));
        int previous = points.getOrDefault(id, 0);
        // Пока держится отключка, админ может только протрезвить (clear), но не сбить на число.
        if (hold.containsKey(id) && next < scale) return;
        Lie lying = lie.get(id);
        if (lying != null && lying.blackout) return;
        points.put(id, next);

        DrunkStage oldStage = DrunkStage.of(previous, scale);
        DrunkStage newStage = DrunkStage.of(next, scale);
        if (newStage != oldStage) {
            onStageChanged(player, oldStage, newStage);
        }
        if (next >= scale && previous < scale) {
            startHold(player);
            // Предел шкалы достигнут: медаль «всему нужно знать меру» и подобные.
            ProfileManager profiles = plugin.profileManager();
            if (profiles != null) profiles.drunkMax(player);
        }
        if (next == 0) {
            decayProgress.remove(id);
        }
    }

    /** Протрезвить полностью. */
    void clear(Player player) {
        if (player == null) return;
        UUID id = player.getUniqueId();
        points.remove(id);
        decayProgress.remove(id);
        hangover.remove(id);
        lastStage.remove(id);
        hold.remove(id);
        sway.remove(id);
        nextFall.remove(id);
        lastWarning.remove(id);
        nextPuke.remove(id);
        warnings.remove(id);
        practice.remove(id);
        Lie state = lie.remove(id);
        if (state != null) {
            release(player, state);
        }
        clearEffects(player);
    }

    /** Начать похмелье. */
    void startHangover(Player player, int ticks) {
        if (player == null || !settings.hangover()) return;
        hangover.put(player.getUniqueId(), Math.max(20, ticks));
    }

    /** Сколько тиков похмелья осталось (0 — нет). */
    int hangoverTicks(UUID id) {
        return hangover.getOrDefault(id, 0);
    }

    // ===== ТИК ИГРОКОВ =====

    private void tickPlayers() {
        int scale = settings.scale();
        for (Player player : Bukkit.getOnlinePlayers()) {
            UUID id = player.getUniqueId();
            if (player.isDead() || player.getGameMode() == GameMode.SPECTATOR) continue;

            Lie resting = lie.get(id);
            if (resting != null) {
                if (!resting.blackout) maybePuke(player, stage(player));
                continue;
            }
            if (settings.ignoreCreative() && player.getGameMode() == GameMode.CREATIVE) {
                dropBoons(player, Set.of());
                continue;
            }
            if (points(id) >= scale && !hold.containsKey(id)) startHold(player);

            int value = points.getOrDefault(id, 0);
            if (value > 0 && lie.get(id) == null && hold.get(id) == null) {
                int progress = decayProgress.merge(id, 20, Integer::sum);
                if (progress >= settings.decayTicks()) {
                    int left = progress - settings.decayTicks();
                    value = Math.max(0, value - 1);
                    if (left > 0) decayProgress.put(id, left);
                    else decayProgress.remove(id);
                    points.put(id, value);
                    DrunkStage stage = DrunkStage.of(value, scale);
                    if (stage != DrunkStage.of(value + 1, scale)) {
                        onStageChanged(player, DrunkStage.of(value + 1, scale), stage);
                    }
                }
            }

            DrunkStage stage = DrunkStage.of(value, scale);

            if (stage == DrunkStage.SOBER && lie.get(id) == null) {
                dropBoons(player, Set.of());
                applyHangover(player, id);
                continue;
            }

            applyStage(player, stage);
            applyHangover(player, id);
            if (standing(player) && stage.atLeast(DrunkStage.WASTED) && stage != DrunkStage.BLACKOUT
                    && !nextFall.containsKey(id)) {
                double chance = stage.stumbleChance();
                if (player.isSprinting()) chance *= 2;
                if (player.isSneaking()) chance *= stage.atLeast(DrunkStage.LOST) ? .7 : .15;
                if (random.nextDouble() < chance) {
                    startLie(player, 0, false);
                    continue;
                }
            }
            maybePuke(player, stage);
        }
    }

    // Deadlines use server ticks, not the phase of the once-per-second effects task.
    private void tickStates(Player player) {
        UUID id = player.getUniqueId();
        int now = Bukkit.getCurrentTick();
        Integer cooldown = nextFall.get(id);
        if (cooldown != null && now - cooldown >= 0) nextFall.remove(id);
        Integer due = warnings.get(id);
        if (due != null && now - due >= 0) {
            warnings.remove(id);
            DrunkStage stage = stage(player);
            if ((!lie.containsKey(id) || !lie.get(id).blackout) && stage.atLeast(DrunkStage.QUEASY) && settings.pukeRate() > 0
                    && !player.isInsideVehicle() && !player.isSleeping()) {
                vomit.burst(player, settings, stage);
            }
        }
        Integer deadline = hold.get(id);
        if (deadline != null && now - deadline >= 0 && !player.isSleeping() && !player.isInsideVehicle()
                && !player.isGliding() && !player.isFlying() && !player.isInWater() && player.isOnGround()) {
            hold.remove(id);
            decayProgress.remove(id);
            startLie(player, randomBetween(settings.blackoutLieMinSeconds(), settings.blackoutLieMaxSeconds()) * 20, true);
        }
        Lie state = lie.get(id);
        if (state == null) return;
        if (state.blackout && now - state.wakeTick >= 0) {
            // Wake up mentally, not physically: keep the crawl pose and its client ceiling.
            lie.put(id, new Lie(now, false, new GetUp(DrunkStage.BLACKOUT, random, settings.minigameZone(), settings.minigameSeconds())));
            finishBlackout(player);
            return;
        }
        keepProne(player);
        if (state.blackout) {
            for (var type : new PotionEffectType[]{PotionEffectType.BLINDNESS, PotionEffectType.DARKNESS}) {
                if (!player.hasPotionEffect(type)) player.addPotionEffect(new PotionEffect(type,
                        Math.max(1, state.wakeTick - now), 0, false, false, false));
            }

        }
    }

    private void startHold(Player player) {
        UUID id = player.getUniqueId();
        if (hold.containsKey(id)) return;
        Lie current = lie.get(id);
        if (current != null && current.blackout) return;
        if (current != null) release(player, lie.remove(id));
        hold.put(id, Bukkit.getCurrentTick() + settings.blackoutHoldSeconds() * 20);
        points.put(id, settings.scale());
        dropBoons(player, Set.of());
        player.getWorld().playSound(player.getLocation(), Sound.ENTITY_PLAYER_BURP,
                SoundCategory.PLAYERS, 1.0F, 0.5F);
        maybePuke(player, DrunkStage.BLACKOUT);
    }

    private void finishBlackout(Player player) {
        UUID id = player.getUniqueId();
        points.put(id, Math.max(1, settings.scale() * settings.blackoutWakePercent() / 100));
        decayProgress.remove(id);
        startHangover(player, hangoverTicks());
    }

    private void startLie(Player player, int ticks, boolean blackout) {
        UUID id = player.getUniqueId();
        if (lie.containsKey(id)) return;
        lie.put(id, new Lie(Bukkit.getCurrentTick() + (blackout ? ticks : 40), blackout,
                blackout ? null : new GetUp(stage(player), random, settings.minigameZone(), settings.minigameSeconds())));
        sway.remove(id);
        player.setVelocity(new Vector());
        keepProne(player);
        player.getWorld().playSound(player.getLocation(), Sound.BLOCK_MUD_BREAK, SoundCategory.PLAYERS, .8f, .6f);
        player.getWorld().spawnParticle(Particle.POOF, player.getLocation(), 8, .35, .1, .35, .025);
        player.sendActionBar(Component.empty());
    }

    private void release(Player player, Lie state) {
        if (!state.blackout) player.clearTitle();
        restoreCeiling(player);
        player.setPose(Pose.STANDING, false);
        if (!state.blackout) player.sendActionBar(Component.empty());
        else for (var type : new PotionEffectType[]{PotionEffectType.BLINDNESS, PotionEffectType.DARKNESS}) {
            PotionEffect active = player.getPotionEffect(type);
            if (active != null && !active.hasIcon() && !active.hasParticles() && !active.isInfinite()
                    && active.getDuration() <= Math.max(0, state.wakeTick - Bukkit.getCurrentTick()) + 3) {
                player.removePotionEffect(type);
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void preventBed(org.bukkit.event.player.PlayerBedEnterEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        if (lie.containsKey(id) || hold.containsKey(id)) event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        Lie state = lie.get(event.getPlayer().getUniqueId());
        if (state == null || !event.hasChangedPosition() || event instanceof org.bukkit.event.player.PlayerTeleportEvent) return;
        Location stay = event.getFrom().clone();
        Location to = event.getTo();
        stay.setYaw(to.getYaw());
        stay.setPitch(to.getPitch());
        // Do not leave a floating player if the floor is removed.
        stay.setY(Math.min(stay.getY(), to.getY()));
        event.setTo(stay);
    }

    // ===== ЭФФЕКТЫ СТАДИЙ =====

    /**
     * Что делает стадия. Баффы выдаём только на первых двух («весело»), дальше их
     * снимаем: поднялся на ступень — старые плюшки уходят, иначе к «Краю» игрок
     * оставался бы с полным набором усилений.
     */
    private void applyStage(Player player, DrunkStage stage) {
        applyBoons(player, stage);

        if (stage.atLeast(DrunkStage.SWAYING)) {
            effect(player, PotionEffectType.SLOWNESS, 0);
        }
        if (stage.atLeast(DrunkStage.QUEASY)) {
            effect(player, PotionEffectType.NAUSEA, 0);
            effect(player, PotionEffectType.SLOWNESS, 1);
        }
        if (stage.atLeast(DrunkStage.WASTED)) {
            effect(player, PotionEffectType.NAUSEA, 1);
            effect(player, PotionEffectType.SLOWNESS, 2);
            effect(player, PotionEffectType.WEAKNESS, 0);
            maybeDropItem(player);
        }
        if (stage.atLeast(DrunkStage.EDGE)) {
            effect(player, PotionEffectType.SLOWNESS, 3);
            effect(player, PotionEffectType.WEAKNESS, 1);
            edgePulse(player);
        }


        hiccup(player, stage);
        vision(player, stage);

    }

    /**
     * Баффы стадии. Помним, что выдали именно мы ({@code boons}), поэтому чужие зелья
     * не трогаем, а свои снимаем сразу, как только стадия их больше не даёт.
     */
    private void applyBoons(Player player, DrunkStage stage) {
        Set<PotionEffectType> wanted = new HashSet<>();
        if (stage == DrunkStage.TIPSY) {
            wanted.add(PotionEffectType.ABSORPTION);
        } else if (stage == DrunkStage.TALKATIVE) {
            wanted.add(PotionEffectType.ABSORPTION);
            wanted.add(PotionEffectType.SPEED);
            wanted.add(PotionEffectType.LUCK);
        }
        dropBoons(player, wanted);
        if (wanted.isEmpty()) return;
        Set<PotionEffectType> applied = boons.computeIfAbsent(player.getUniqueId(), key -> new HashSet<>());
        for (PotionEffectType type : wanted) {
            player.addPotionEffect(new PotionEffect(type, EFFECT_TICKS, 0, true, false, false));
            applied.add(type);
        }
    }

    /** Снять всё, что мы выдали, кроме перечисленного. */
    private void dropBoons(Player player, Set<PotionEffectType> keep) {
        UUID id = player.getUniqueId();
        Set<PotionEffectType> applied = boons.get(id);
        if (applied == null || applied.isEmpty()) return;
        for (PotionEffectType type : BOONS) {
            if (!applied.contains(type) || keep.contains(type)) continue;
            player.removePotionEffect(type);
            applied.remove(type);
        }
        if (applied.isEmpty()) boons.remove(id);
    }

    private void effect(Player player, PotionEffectType type, int amplifier) {
        player.addPotionEffect(new PotionEffect(type, EFFECT_TICKS, Math.max(0, amplifier),
                true, false, false));
    }

    /** Снимаем всё, что навесили мы сами (и что не должно висеть после протрезвления). */
    private void clearEffects(Player player) {
        UUID id = player.getUniqueId();
        Set<PotionEffectType> applied = boons.remove(id);
        if (applied != null) {
            for (PotionEffectType type : applied) player.removePotionEffect(type);
        }
        player.removePotionEffect(PotionEffectType.NAUSEA);
        player.removePotionEffect(PotionEffectType.BLINDNESS);
        player.removePotionEffect(PotionEffectType.WEAKNESS);
        player.removePotionEffect(PotionEffectType.SLOWNESS);

    }

    private boolean standing(Player player) {
        if (player.isDead() || player.isInsideVehicle() || player.isGliding() || player.isClimbing() || player.isInWater()
                || player.isSwimming() || player.isSleeping() || !player.isOnGround()) return false;
        if (lie.containsKey(player.getUniqueId())) return false;
        GameMode mode = player.getGameMode();
        return mode == GameMode.SURVIVAL || mode == GameMode.ADVENTURE;
    }

    /** Боковое движение считаем от ввода игрока, без накопления прошлых толчков. */
    private void swayTick() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            UUID id = player.getUniqueId();
            if (player.isDead()) continue;
            if (hold.containsKey(id) || lie.containsKey(id) || warnings.containsKey(id) || nextFall.containsKey(id)) {
                tickStates(player);
            }
            DrunkStage stage = stage(player);
            if (!settings.wobble() || !stage.atLeast(DrunkStage.SWAYING) || !standing(player)
                    || player.isFlying() || player.isClimbing() || player.isInWater()) {
                sway.remove(id);
                continue;
            }
            var input = player.getCurrentInput();
            int forward = (input.isForward() ? 1 : 0) - (input.isBackward() ? 1 : 0);
            int side = (input.isRight() ? 1 : 0) - (input.isLeft() ? 1 : 0);
            Sway walk = sway.computeIfAbsent(id, ignored -> new Sway());
            if (stage.staggerSpeed() > 0 && (stage.atLeast(DrunkStage.REELING) || forward == 0 && side == 0)) {
                // Short independent steps, with a gradually turning heading and occasional lurches.
                if (walk.steps-- <= 0) {
                    walk.heading = random.nextDouble() * Math.PI * 2;
                    walk.steps = randomBetween(5, 14);
                }
                walk.phase += .4;
                walk.heading += .16 * Math.sin(walk.phase);
                if (stage.atLeast(DrunkStage.LOST)) {
                    // Suppress walking input only while grounded. Velocity still moves the player.
                    player.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 5, 6, true, false, false));
                }
                double speed = stage.staggerSpeed() * (.95 + .35 * Math.sin(2 * walk.phase));
                if (player.isSneaking()) speed *= stage.atLeast(DrunkStage.LOST) ? .75 : .3;
                Vector velocity = player.getVelocity();
                if (velocity.lengthSquared() > .36) continue;
                Vector step = new Vector(Math.cos(walk.heading), 0, Math.sin(walk.heading)).multiply(speed);
                if (!stage.atLeast(DrunkStage.LOST)) step.add(velocity.clone().setY(0).multiply(.45));
                player.setVelocity(step.setY(velocity.getY()));
                continue;
            }
            if (forward == 0 && side == 0) {
                if (walk.lastStep != null && stage.atLeast(DrunkStage.WASTED) && !player.isSneaking()) {
                    player.setVelocity(walk.lastStep.multiply(.09).setY(player.getVelocity().getY()));
                }
                walk.lastStep = null;
                continue;
            }
            double yaw = Math.toRadians(player.getLocation().getYaw());
            Vector dir = new Vector(-Math.sin(yaw)*forward - Math.cos(yaw)*side, 0,
                    Math.cos(yaw)*forward - Math.sin(yaw)*side).normalize();
            walk.lastStep = dir;
            walk.phase += .24;
            double drift = Math.sin(walk.phase) * DrunkWalk.sway(stage)
                    + Math.sin(walk.phase * .43) * DrunkWalk.wander(stage) * .65;
            if (player.isSneaking()) drift *= .2;
            Vector velocity = player.getVelocity();
            if (velocity.lengthSquared() > .25) continue;
            // Replace lateral drift rather than accumulating the previous impulse.
            Vector lateral = new Vector(-dir.getZ(), 0, dir.getX());
            player.setVelocity(velocity.add(lateral.multiply(drift - velocity.dot(lateral))));
        }
    }

    /** «Ик»: тихий звук отрыжки. Никаких надписей — только звук. */
    private void hiccup(Player player, DrunkStage stage) {
        if (stage == DrunkStage.TIPSY) return;
        double chance = stage.atLeast(DrunkStage.WASTED) ? 0.25 : 0.12;
        if (random.nextDouble() > chance) return;
        player.getWorld().playSound(player.getLocation(), Sound.ENTITY_PLAYER_BURP,
                SoundCategory.PLAYERS, 0.35F, 1.7F);
    }

    /** В глазах двоится: у случайного блока рядом появляется его копия на секунду. */
    private void vision(Player player, DrunkStage stage) {
        World world = player.getWorld();
        Location eyes = player.getEyeLocation();

        if (stage.atLeast(DrunkStage.EDGE)) {
            world.spawnParticle(Particle.CLOUD, eyes.clone().add(eyes.getDirection().multiply(0.8)),
                    4, 0.5, 0.3, 0.5, 0.01);
        }
    }

    /** «Край»: слепота пульсами и звон в ушах. */
    private void edgePulse(Player player) {
        if (random.nextDouble() < 0.25) {
            player.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 14, 0, true, false, false));
        }
        if (random.nextDouble() < 0.2) {
            player.getWorld().playSound(player.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME,
                    SoundCategory.PLAYERS, 0.2F, 0.5F);
        }
    }

    /** Руки не слушаются: иногда предмет выскальзывает из руки. */
    private void maybeDropItem(Player player) {
        if (random.nextDouble() > 0.02) return;
        ItemStack held = player.getInventory().getItemInMainHand();
        if (held.getType() == Material.AIR) return;
        ItemStack drop = held.clone();
        drop.setAmount(1);
        held.setAmount(held.getAmount() - 1);
        player.getInventory().setItemInMainHand(held.getAmount() <= 0 ? new ItemStack(Material.AIR) : held);
        Location at = player.getLocation().add(0, 1.0, 0);
        player.getWorld().dropItem(at, drop);
        player.getWorld().playSound(at, Sound.ENTITY_ITEM_PICKUP, SoundCategory.PLAYERS, 0.4F, 0.6F);
    }

    private void maybePuke(Player player, DrunkStage stage) {
        if (!stage.atLeast(DrunkStage.QUEASY) || settings.pukeRate() <= 0
                || player.isInsideVehicle() || player.isSleeping()) return;
        UUID id = player.getUniqueId();
        int now = Bukkit.getCurrentTick();
        if (warnings.containsKey(id)) return;
        Integer due = nextPuke.get(id);
        int min = stage.nauseaInterval();
        int delay = Math.clamp((long) (randomBetween(min, min * 2) / settings.pukeRate()), 3, 86400);
        if (due == null && stage != DrunkStage.BLACKOUT) {
            nextPuke.put(id, now + 20 * delay);
            return;
        }
        if (due != null && now - due < 0) return;
        nextPuke.put(id, now + 20 * delay);
        Integer last = lastWarning.get(id);
        if (last != null && now - last < 240) {
            warnings.put(id, now + 20);
            return;
        }
        lastWarning.put(id, now);
        Component line = Component.text("<" + player.getName() + "> " + WARNINGS[random.nextInt(WARNINGS.length)]);
        for (Player viewer : player.getWorld().getPlayers()) {
            if (viewer.canSee(player) && viewer.getLocation().distanceSquared(player.getLocation()) <= 32 * 32) {
                viewer.sendMessage(line);
            }
        }
        if (stage.atLeast(DrunkStage.COLLAPSING) || random.nextInt(12) != 0) warnings.put(id, now + 30);
    }

    private int randomBetween(int min, int max) {
        if (max <= min) return min;
        return min + random.nextInt(max - min + 1);
    }

    /** Похмелье: тошнота, слабость и замедление. Без надписей — только состояние. */
    private void applyHangover(Player player, UUID id) {
        Integer left = hangover.get(id);
        if (left == null) return;
        if (left <= 0) {
            hangover.remove(id);
            return;
        }
        hangover.put(id, left - 20);
        player.addPotionEffect(new PotionEffect(PotionEffectType.NAUSEA, EFFECT_TICKS, 0, true, false, false));
        player.addPotionEffect(new PotionEffect(PotionEffectType.WEAKNESS, EFFECT_TICKS, 0, true, false, false));
        player.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, EFFECT_TICKS, 0, true, false, false));
    }

    /**
     * Смена стадии. Игроку про шкалу не сообщаем ничего. Баффы прошлой
     * стадии снимаем сразу, чтобы они не тянулись за игроком вниз по лестнице.
     */
    private void onStageChanged(Player player, DrunkStage from, DrunkStage to) {
        lastStage.put(player.getUniqueId(), to);
        if (from == to) return;
        if (!to.atLeast(DrunkStage.QUEASY)) {
            warnings.remove(player.getUniqueId());
            nextPuke.remove(player.getUniqueId());
        }
        if (to == DrunkStage.SOBER) {
            dropBoons(player, Set.of());
            return;
        }
        applyBoons(player, to);
        // Never inherit a mild stage's long wait after drinking more.
        if (to.ordinal() > from.ordinal() && to.atLeast(DrunkStage.REELING)) {
            int due = Bukkit.getCurrentTick() + Math.min(10, to.nauseaInterval()) * 10;
            nextPuke.merge(player.getUniqueId(), due, (old, earlier) -> old - earlier < 0 ? old : earlier);
        }
    }

    private boolean alcohol(ItemStack item) {
        if (BambooBarrel.isBarrelDrink(item)) return unitsOf(item) > 0;
        return Shaker.isDrink(item) && DrinkRecipes.current().alcoholOf(Shaker.getDrinkType(item)) > 0;
    }

    @EventHandler(ignoreCancelled = true)
    public void toast(org.bukkit.event.player.PlayerInteractEntityEvent event) {
        if (!(event.getRightClicked() instanceof Player other)) return;
        Player player = event.getPlayer();
        if (player == other || player.isDead() || other.isDead() || player.getGameMode() == GameMode.SPECTATOR
                || other.getGameMode() == GameMode.SPECTATOR || player.getLocation().distanceSquared(other.getLocation()) > 16
                || !alcohol(player.getInventory().getItem(event.getHand()))) return;
        boolean main = alcohol(other.getInventory().getItemInMainHand());
        if (!main && !alcohol(other.getInventory().getItemInOffHand())) return;
        event.setCancelled(true);
        int now = Bukkit.getCurrentTick();
        if (now - toastTicks.getOrDefault(player.getUniqueId(), now - 30) < 30
                || now - toastTicks.getOrDefault(other.getUniqueId(), now - 30) < 30) return;
        toastTicks.put(player.getUniqueId(), now);
        toastTicks.put(other.getUniqueId(), now);
        player.swingHand(event.getHand());
        other.swingHand(main ? org.bukkit.inventory.EquipmentSlot.HAND : org.bukkit.inventory.EquipmentSlot.OFF_HAND);
        Location at = player.getEyeLocation().add(other.getEyeLocation()).multiply(.5).subtract(0, .35, 0);
        at.getWorld().playSound(at, Sound.BLOCK_GLASS_HIT, SoundCategory.PLAYERS, 1f, 1.6f);
        at.getWorld().spawnParticle(Particle.END_ROD, at, 6, .12, .08, .12, .025);
        ProfileManager profiles = plugin.profileManager();
        if (profiles != null) {
            profiles.clinked(player);
            profiles.clinked(other);
        }
    }

    private static boolean meal(ItemStack item) {
        if (item == null || item.getType().isAir()) return false;
        var consumable = item.getData(io.papermc.paper.datacomponent.DataComponentTypes.CONSUMABLE);
        return item.hasData(io.papermc.paper.datacomponent.DataComponentTypes.FOOD) && consumable != null
                && consumable.animation() == io.papermc.paper.datacomponent.item.consumable.ItemUseAnimation.EAT;
    }

    // Start the ordinary use animation without changing hunger or permanently editing the stack.
    @EventHandler(priority = EventPriority.HIGH)
    public void fullMeal(org.bukkit.event.player.PlayerInteractEvent event) {
        Player player = event.getPlayer();
        if (!event.getAction().isRightClick() || event.getHand() == null || player.getFoodLevel() < 20
                || points(player.getUniqueId()) <= 0 || !meal(event.getItem()) || player.isHandRaised()
                || player.hasCooldown(event.getItem()) || event.useItemInHand() == org.bukkit.event.Event.Result.DENY
                || player.getGameMode() == GameMode.SPECTATOR) return;
        if (event.getClickedBlock() != null && event.getClickedBlock().getType().isInteractable() && !player.isSneaking()) return;
        player.startUsingItem(event.getHand());
    }

    private void queueMeal(Player player, ItemStack item) {
        ItemStack visual = item.clone();
        visual.setAmount(1);
        var task = new org.bukkit.scheduler.BukkitRunnable() {
            @Override public void run() {
            meals.removeIf(t -> t.getTaskId() == getTaskId());
            if (player.isOnline() && !player.isDead()) vomit.food(player, settings, visual);
            }
        };
        meals.add(task.runTaskLater(plugin, 160L));
    }

    // ===== СЛУШАТЕЛИ =====

    /**
     * Выпитое и съеденное: алкоголь добавляет, молоко и вода убирают, еда закусывает.
     *
     * <p>Слушаем на MONITOR, то есть после всех, кто решает, что вообще произойдёт:
     * если событие отменили, ничего не считаем.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onConsume(PlayerItemConsumeEvent event) {
        Player player = event.getPlayer();
        ItemStack item = event.getItem();

        if (BambooBarrel.isBarrelDrink(item)) {
            int units = unitsOf(item);
            if (units > 0) add(player, units);
            ProfileManager profiles = plugin.profileManager();
            if (profiles != null) profiles.drinkConsumed(player, BambooBarrel.getBarrelDrinkId(item));
            return;
        }
        // Напиток из шейкера: крепость задаётся строкой alcohol в recipe-poilo.yml.
        String shakerDrink = Shaker.isDrink(item) ? Shaker.getDrinkType(item) : null;
        if (shakerDrink != null) {
            int units = DrinkRecipes.current().alcoholOf(shakerDrink);
            if (units > 0) add(player, units);
            ProfileManager profiles = plugin.profileManager();
            if (profiles != null) profiles.drinkConsumed(player, shakerDrink);
            return;
        }
        if (item.getType() == Material.MILK_BUCKET) {
            hangover.remove(player.getUniqueId());
            add(player, -settings.milkUnits());
            return;
        }
        if (WaterBottle.isWaterBottle(item)) {
            Integer left = hangover.get(player.getUniqueId());
            if (left != null) hangover.put(player.getUniqueId(), Math.max(0, left - hangoverTicks() / 2));
            add(player, -settings.waterUnits());
            return;
        }
        if (meal(item) && points(player.getUniqueId()) > 0) queueMeal(player, item);
        if (item.getType().isEdible()) {
            add(player, -settings.foodUnits());
        }
    }

    /** Сколько единиц даёт глоток этого напитка: качество берём из бутылочки. */
    int unitsOf(ItemStack item) {
        String drinkId = BambooBarrel.getBarrelDrinkId(item);
        if (drinkId == null) return 0;
        // Своего профиля в napitki.yml нет — работает alcohol из recipe-poilo.yml.
        if (BarrelDrinks.current().ownKeys(drinkId).isEmpty()) {
            int alcohol = DrinkRecipes.current().alcoholOf(drinkId);
            if (alcohol > 0) return alcohol;
        }
        BarrelDrinks.Profile profile = BarrelDrinks.current().of(drinkId);
        int tier = profile.tierAfterTransfers(BambooBarrel.getRumYears(item),
                BambooBarrel.getRumTransfers(item));
        return profile.drunkFor(tier);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        Integer saved = points.get(id);
        if (saved != null) points.put(id, Math.min(saved, settings.scale()));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        toastTicks.remove(id);
        decayProgress.remove(id);
        lastStage.remove(id);
        hangover.remove(id);
        boons.remove(id);
        hold.remove(id);
        sway.remove(id);
        nextFall.remove(id);
        lastWarning.remove(id);
        nextPuke.remove(id);
        warnings.remove(id);
        practice.remove(id);
        Lie state = lie.remove(id);
        if (state != null) {
            release(event.getPlayer(), state);
        }
        save();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent event) {
        clear(event.getEntity());
    }

    /** Спал пьяным — проснулся трезвым, но с похмельем. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onWakeUp(PlayerBedLeaveEvent event) {
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();
        // Отключку не сбить сном.
        if (hold.containsKey(id)) return;

        if (lie.containsKey(id)) return;
        int value = points.getOrDefault(id, 0);
        if (value <= 0) return;
        clear(player);
        if (value * DrunkStage.MAX_POINTS >= settings.scale() * 25) {
            startHangover(player, hangoverTicks());
        }
    }

    /** «Море по колено»: пьяному падать не так больно. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFallDamage(EntityDamageEvent event) {
        if (event.getCause() != EntityDamageEvent.DamageCause.FALL) return;
        if (!(event.getEntity() instanceof Player player)) return;
        DrunkStage stage = stage(player);
        if (!stage.atLeast(DrunkStage.TIPSY) || stage.atLeast(DrunkStage.EDGE)) return;
        event.setDamage(Math.min(event.getDamage(), 1.0));
    }

    @EventHandler(ignoreCancelled = true)
    public void cleanPuddle(org.bukkit.event.entity.EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof Player && vomit.clean(event.getEntity())) event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void wipePuddle(org.bukkit.event.player.PlayerInteractEntityEvent event) {
        if (vomit.clean(event.getRightClicked())) event.setCancelled(true);
    }

    /** Лужи в выгружаемом чанке убираем сразу: иначе они остались бы навсегда. */
    @EventHandler
    public void onChunkUnload(ChunkUnloadEvent event) {
        vomit.restoreChunk(event.getWorld(), event.getChunk().getX(), event.getChunk().getZ());
    }

    /**
     * Пьяная речь. Стоим на HIGH: обработчик профиля на HIGHEST, значит он получит уже
     * пьяный текст и подпишет его префиксом как обычно.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        if (!settings.slurredChat()) return;
        Player player = event.getPlayer();
        DrunkStage stage = DrunkStage.of(points(player.getUniqueId()), settings.scale());
        if (stage == DrunkStage.SOBER || stage == DrunkStage.TIPSY) return;
        String message = PlainTextComponentSerializer.plainText().serialize(event.message());
        if (message.isBlank()) return;
        String slurred = DrunkSpeech.slur(message, stage, random);
        if (slurred != null && !slurred.equals(message)) {
            event.message(Component.text(slurred));
        }
    }

    // ===== СОХРАНЕНИЕ =====

    private void loadStore() {
        if (!Files.exists(storePath)) return;
        try {
            YamlConfiguration yaml = YamlConfiguration.loadConfiguration(storePath.toFile());
            if (yaml.getConfigurationSection("players") != null) {
                for (String key : yaml.getConfigurationSection("players").getKeys(false)) {
                    try {
                        UUID id = UUID.fromString(key);
                        int value = yaml.getInt("players." + key, 0);
                        if (value > 0) points.put(id, value);
                    } catch (IllegalArgumentException ignored) {
                        // Ключ не UUID — пропускаем, файл мог править человек.
                    }
                }
            }
        } catch (RuntimeException ex) {
            plugin.getLogger().warning("Не читается data/" + FILE + ": " + ex.getMessage());
        }
    }

    /** Записать всех, кто сейчас в игре, и всех, кто остался в памяти. */
    void save() {
        YamlConfiguration yaml = new YamlConfiguration();
        for (Map.Entry<UUID, Integer> entry : points.entrySet()) {
            if (entry.getValue() != null && entry.getValue() > 0) {
                yaml.set("players." + entry.getKey(), entry.getValue());
            }
        }
        try {
            yaml.save(storePath.toFile());
        } catch (Exception ex) {
            plugin.getLogger().warning("Не сохраняется data/" + FILE + ": " + ex.getMessage());
        }
    }

    /** Для тестов и команды: сколько фантомных блоков и луж сейчас живо. */
    int phantomCount() {
        return vomit.phantoms();
    }

    int puddleCount() {
        return vomit.puddles();
    }
}
