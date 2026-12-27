package com.yourserver.adaptation;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.Particle;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.event.inventory.PrepareGrindstoneEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.inventory.AnvilInventory;
import org.bukkit.inventory.GrindstoneInventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

public class DiceRollListener implements Listener, CommandExecutor {

    private final JavaPlugin plugin;
    private final Map<UUID, BukkitTask> rollingTasks = new HashMap<>();
    private final Map<UUID, Integer> waitingForHit = new HashMap<>();
    private final Map<UUID, BossBar> playerBossBars = new HashMap<>();
    /** Очередь значений из /d20: следующие кости выпадают по ней, хвост — последнее значение. */
    private final Map<UUID, java.util.ArrayDeque<Integer>> diceQueue = new HashMap<>();
    private final Map<UUID, Integer> lastDice = new HashMap<>();
    /** Булава: выпавшие за падение кубы (1–6), ждут удара для суммы. */
    private final Map<UUID, Integer> activeCheaters = new HashMap<>();
    private final Map<UUID, Long> cheatCooldowns = new HashMap<>();
    private final Map<UUID, List<Integer>> maceValues = new HashMap<>();
    private final Map<UUID, Integer> macePending = new HashMap<>();
    private final Map<UUID, Integer> maceFallAdded = new HashMap<>();
    private final Map<UUID, BukkitTask> maceTasks = new HashMap<>();
    // Новый «Бросок I» — механика с титлбаром; «Бросок old» — прежняя (боссбар).
    private static final String CHAR_LORE_NEW = "§dБросок I";
    private static final String CHAR_LORE_OLD = "§dБросок old";

    // Новый бросок: крутка в титле сразу от крита, готовый результат - 5 секунд на удар.
    private static final int NEW_ROLL_TICKS = 8;
    private static final int NEW_READY_TICKS = 100;
    private final Map<UUID, DiceRules.Phase> newPhases = new HashMap<>();
    /** Скрытый пул удачи: копится с низких костей, каждое очко +1 к числу. */
    private final Map<UUID, Integer> newLuck = new HashMap<>();
    /** Сколько кубов в следующем комбо-прокруте (отсутствует — один). */
    private final Map<UUID, Integer> newNextDice = new HashMap<>();
    /** Итоговые значения текущего готового броска, по порядку костей. */
    private final Map<UUID, List<Integer>> newRollValues = new HashMap<>();
    private final Map<UUID, Integer> newRolledDice = new HashMap<>();
    /** Жертвы наших же эхо-кубов: их урон не должен заново крутить бросок. */
    private final Set<UUID> echoing = new HashSet<>();
    private final Map<UUID, BukkitTask> newTasks = new HashMap<>();
    /** Заряд атаки в прошлом тике: ванилла обнуляет его до события урона. */
    private final Map<UUID, Float> attackReady = new HashMap<>();
    private BukkitTask readyTask;

    static String loreLine(DiceRules.Variant variant) {
        return variant == DiceRules.Variant.OLD ? CHAR_LORE_OLD : CHAR_LORE_NEW;
    }

    // Ссылка на основной плагин, чтобы вызывать метод лома адаптации
    private final AdaptationPlugin adaptationPlugin;

    public DiceRollListener(JavaPlugin plugin) {
        this.plugin = plugin;
        // Один и тот же плагин, поэтому безопасно сохраняем ссылку.
        // Если вдруг класс используется отдельно — просто не ломаем адаптацию.
        this.adaptationPlugin =
                plugin instanceof AdaptationPlugin
                        ? (AdaptationPlugin) plugin
                        : null;
        // Ванилла сбрасывает заряд атаки до события урона, поэтому готовность
        // к криту снимаем каждый тик и в момент удара берём свежий снимок.
        this.readyTask = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            for (Player online : Bukkit.getOnlinePlayers()) {
                attackReady.put(online.getUniqueId(), online.getCooledAttackStrength(0.5f));
                tickMaceFall(online);
            }
        }, 1L, 1L);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length < 1) {
            sender.sendMessage(ChatColor.RED + "Использование: /d20 <числа 1...20 через пробел> — следующие кости выпадут по этим значениям");
            return true;
        }

        // /d20 <числа…> — заданные значения для следующих костей (хвост повторяет последнее).
        if (!(sender instanceof Player player)) {
            sender.sendMessage(ChatColor.RED + "Эту команду может использовать только игрок.");
            return true;
        }
        java.util.ArrayDeque<Integer> queue = new java.util.ArrayDeque<>();
        for (String arg : args) {
            int value;
            try {
                value = Integer.parseInt(arg);
            } catch (NumberFormatException e) {
                sender.sendMessage(ChatColor.RED + "Нужны целые числа от 1 до 20: /d20 5 12 3");
                return true;
            }
            if (value < 1 || value > 20) {
                sender.sendMessage(ChatColor.RED + "Число куба должно быть от 1 до 20: " + value);
                return true;
            }
            queue.addLast(value);
        }
        diceQueue.put(player.getUniqueId(), queue);
        lastDice.remove(player.getUniqueId());
        player.sendMessage(ChatColor.GREEN + "Следующие кубы выпадут: " + queue);
        return true;
    }

    // ===== МЕТОДЫ ДЛЯ ПРОВЕРКИ ЛОРА "БРОСОК" =====
    /** Вид броска на предмете: лор «Бросок I» — новый, «Бросок old» — старый; иначе null. */
    static DiceRules.Variant variantOf(ItemStack item) {
        if (item == null || item.getType() == Material.AIR || !item.hasItemMeta()) return null;
        ItemMeta meta = item.getItemMeta();
        if (meta == null || !meta.hasLore()) return null;

        for (String line : meta.getLore()) {
            DiceRules.Variant variant = DiceRules.variantOfLine(ChatColor.stripColor(line));
            if (variant != null) return variant;
        }
        return null;
    }

    public boolean hasD20Lore(ItemStack item) {
        return variantOf(item) != null;
    }

    // ===== ПРОВЕРКА АДАПТАЦИИ (для запрета объединения) =====
    private boolean hasAdaptationLore(ItemStack item) {
        if (item == null || item.getType() == Material.AIR || !item.hasItemMeta()) return false;
        ItemMeta meta = item.getItemMeta();
        if (meta == null || !meta.hasLore()) return false;

        for (String line : meta.getLore()) {
            String cleanLine = ChatColor.stripColor(line).trim();
            if (cleanLine.startsWith("Адаптация")) {
                return true;
            }
        }
        return false;
    }

    // ===== НАКОВАЛЬНЯ: ЗАПРЕТ ОБЪЕДИНЕНИЯ БРОСКА И АДАПТАЦИИ =====
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onAnvilPrepare(PrepareAnvilEvent event) {
        AnvilInventory inv = event.getInventory();
        ItemStack left = inv.getItem(0);
        ItemStack right = inv.getItem(1);

        if (left == null || right == null) return;

        DiceRules.Variant leftVariant = variantOf(left);
        DiceRules.Variant rightVariant = variantOf(right);
        boolean leftHasD20 = leftVariant != null;
        boolean rightHasD20 = rightVariant != null;
        boolean leftHasAdaptation = hasAdaptationLore(left);
        boolean rightHasAdaptation = hasAdaptationLore(right);

        // ЗАПРЕЩАЕМ ОБЪЕДИНЕНИЕ
        if ((leftHasD20 && rightHasAdaptation) || (leftHasAdaptation && rightHasD20)) {
            event.setResult(null);
            return;
        }

        // Если нет броска — выходим
        if (!leftHasD20 && !rightHasD20) return;

        // Новый и старый бросок друг с другом не объединяются.
        if (leftVariant != null && rightVariant != null && leftVariant != rightVariant) {
            event.setResult(null);
            return;
        }
        DiceRules.Variant variant = leftVariant != null ? leftVariant : rightVariant;

        // Бросок (оба вида) можно накладывать на любое оружие и любой предмет, а не только на меч.

        // Проверка несовместимости с Заговором огня
        boolean leftHasFire = left.getEnchantments().containsKey(Enchantment.FIRE_ASPECT);
        boolean rightHasFire = right.getEnchantments().containsKey(Enchantment.FIRE_ASPECT);

        if (left.getType() == Material.ENCHANTED_BOOK && left.getItemMeta() instanceof EnchantmentStorageMeta) {
            leftHasFire = ((EnchantmentStorageMeta) left.getItemMeta()).hasStoredEnchant(Enchantment.FIRE_ASPECT);
        }
        if (right.getType() == Material.ENCHANTED_BOOK && right.getItemMeta() instanceof EnchantmentStorageMeta) {
            rightHasFire = ((EnchantmentStorageMeta) right.getItemMeta()).hasStoredEnchant(Enchantment.FIRE_ASPECT);
        }

        if ((leftHasD20 && rightHasFire) || (rightHasD20 && leftHasFire)) {
            event.setResult(null);
            return;
        }

        // Книга броска слева, оружие справа: базой результата будет предмет справа.
        ItemStack base = left;
        if (leftVariant != null && rightVariant == null
                && left.getType() == Material.ENCHANTED_BOOK && right.getType() != Material.ENCHANTED_BOOK) {
            base = right;
        }

        ItemStack result = event.getResult();
        if (base != left || result == null || result.getType() == Material.AIR) {
            result = base.clone();
        }

        if (right.getType() == Material.ENCHANTED_BOOK && right.getItemMeta() instanceof EnchantmentStorageMeta && result.getType() == Material.ENCHANTED_BOOK) {
            EnchantmentStorageMeta resultStorage = (EnchantmentStorageMeta) result.getItemMeta();
            EnchantmentStorageMeta rightStorage = (EnchantmentStorageMeta) right.getItemMeta();
            if (resultStorage != null && rightStorage != null) {
                rightStorage.getStoredEnchants().forEach((ench, lvl) -> resultStorage.addStoredEnchant(ench, lvl, true));
                result.setItemMeta(resultStorage);
            }
        }

        ItemMeta meta = result.getItemMeta();
        if (meta != null) {
            if (meta.hasEnchant(Enchantment.FIRE_ASPECT)) {
                event.setResult(null);
                return;
            }

            DiceRules.Variant resultVariant = variantOf(result);
            if (resultVariant != null && resultVariant != variant) {
                event.setResult(null);
                return;
            }
            if (resultVariant == null) {
                List<String> lore = meta.hasLore() ? new ArrayList<>(meta.getLore()) : new ArrayList<>();
                lore.add(loreLine(variant));
                meta.setLore(lore);
            }
            meta.setEnchantmentGlintOverride(true);
            result.setItemMeta(meta);
            event.setResult(result);
            try {
                inv.setRepairCost(5);
            } catch (Exception ignored) {}
        }
    }

    // ===== ОСТАЛЬНЫЕ МЕТОДЫ =====
    @EventHandler
    public void onGrindstonePrepare(PrepareGrindstoneEvent event) {
        GrindstoneInventory inv = event.getInventory();
        ItemStack top = inv.getItem(0);
        ItemStack bottom = inv.getItem(1);

        ItemStack targetItem = (top != null) ? top : bottom;
        DiceRules.Variant variant = variantOf(targetItem);
        if (targetItem == null || variant == null) return;

        ItemMeta meta = targetItem.getItemMeta();
        if (meta == null) return;

        int vanillaEnchantsCount = meta.getEnchants().size();
        if (targetItem.getType() == Material.ENCHANTED_BOOK && meta instanceof EnchantmentStorageMeta) {
            vanillaEnchantsCount = ((EnchantmentStorageMeta) meta).getStoredEnchants().size();
        }

        if (vanillaEnchantsCount == 0) {
            event.setResult(null);
            return;
        }

        ItemStack result = targetItem.clone();
        ItemMeta resultMeta = result.getItemMeta();
        if (resultMeta != null) {
            if (resultMeta instanceof EnchantmentStorageMeta) {
                EnchantmentStorageMeta sm = (EnchantmentStorageMeta) resultMeta;
                Set<Enchantment> enchants = new HashSet<>(sm.getStoredEnchants().keySet());
                for (Enchantment ench : enchants) {
                    sm.removeStoredEnchant(ench);
                }
            } else {
                Set<Enchantment> enchants = new HashSet<>(resultMeta.getEnchants().keySet());
                for (Enchantment ench : enchants) {
                    resultMeta.removeEnchant(ench);
                }
            }

            List<String> lore = resultMeta.hasLore() ? new ArrayList<>(resultMeta.getLore()) : new ArrayList<>();
            if (!hasD20Lore(result)) {
                lore.add(loreLine(variant));
            }
            resultMeta.setLore(lore);
            resultMeta.setEnchantmentGlintOverride(true);
            result.setItemMeta(resultMeta);
            event.setResult(result);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onEntityDamage(EntityDamageByEntityEvent event) {
        if (event.isCancelled()) return;

        if (event.getEntity() instanceof Player) {
            Player victim = (Player) event.getEntity();
            UUID victimUUID = victim.getUniqueId();
            boolean victimRolling = (rollingTasks.containsKey(victimUUID) && !waitingForHit.containsKey(victimUUID))
                    || newPhases.get(victimUUID) == DiceRules.Phase.ROLLING;
            if (victimRolling) {
                if (!(event.getDamager() instanceof Player && event.getDamager().equals(victim))) {
                    event.setDamage(event.getDamage() * 0.70);
                    victim.getWorld().spawnParticle(Particle.CRIT, victim.getLocation().add(0, 1, 0), 3, 0.2, 0.2, 0.2, 0.01);
                }
            }
        }

        if (!(event.getDamager() instanceof Player)) return;
        Player attacker = (Player) event.getDamager();
        ItemStack hand = attacker.getInventory().getItemInMainHand();
        DiceRules.Variant variant = variantOf(hand);
        if (variant == null) return;

        UUID uuid = attacker.getUniqueId();

        // Наш собственный эхо-куб попал по жертве — это уже просчитанный урон,
        // новый прокрут от него не запускаем и готовое не тратим.
        if (echoing.contains(event.getEntity().getUniqueId())) return;

        if (variant == DiceRules.Variant.NEW) {
            if (hand.getType() == Material.MACE) {
                spendMace(attacker, uuid);
                return;
            }
            DiceRules.Phase phase = newPhases.get(uuid);
            DiceRules.Action action = DiceRules.onHit(DiceRules.Variant.NEW, phase, countsAsCrit(attacker, hand));
            switch (action) {
                case IGNORE -> {
                    return;
                }
                case START_ROLL -> {
                    startNewRoll(attacker, newNextDice.getOrDefault(uuid, 1));
                    return;
                }
                case SPEND, SPEND_AND_REROLL -> {
                    boolean critSpent = action == DiceRules.Action.SPEND_AND_REROLL;
                    List<Integer> values = new ArrayList<>(newRollValues.getOrDefault(uuid, List.of()));
                    int rolled = newRolledDice.getOrDefault(uuid, values.size());
                    double baseDamage = event.getDamage();
                    cleanupNew(uuid);
                    if (!values.isEmpty()) applyNewSpend(attacker, event, baseDamage, values);
                    if (rolled >= 4) resetNewChain(uuid);
                    // Комбо: трата критом наращивает кубы (1→2→3→4→1), меч и топор только.
                    boolean critWeapon = DiceRules.needsVanillaCrit(hand.getType().name());
                    int next = DiceRules.diceForNextRoll(rolled, critSpent, critWeapon);
                    if (next <= 1) newNextDice.remove(uuid);
                    else newNextDice.put(uuid, next);
                    if (critSpent) {
                        long lastEcho = values.size() > 1 ? DiceRules.echoDelayTicks(values.size() - 1) : 0;
                        if (lastEcho > 0) {
                            // Новые кубы лежат в буфере, пока прошлые эхо-кубы отыграют.
                            newPhases.put(uuid, DiceRules.Phase.ROLLING);
                            showDiceTitle(attacker, spinningFaces(values, false, values.size(),
                                    DiceRules.maxFace(hand.getType().name())), glyphBaseOf(hand));
                            plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                                if (attacker.isOnline()
                                        && newPhases.get(uuid) == DiceRules.Phase.ROLLING
                                        && !newTasks.containsKey(uuid)
                                        && variantOf(attacker.getInventory().getItemInMainHand()) == DiceRules.Variant.NEW) {
                                    startNewRoll(attacker, next);
                                }
                            }, lastEcho);
                        } else {
                            startNewRoll(attacker, next);
                        }
                    }
                    return;
                }
            }
            return;
        }

        // Старый «Бросок old» — как было раньше.
        if (waitingForHit.containsKey(uuid)) {
            int roll = waitingForHit.remove(uuid);
            cleanup(uuid);
            applyDiceEffects(attacker, event, roll);
            return;
        }

        if (rollingTasks.containsKey(uuid)) {
            rollingTasks.get(uuid).cancel();
            rollingTasks.remove(uuid);
        }
        startDiceRoll(attacker);
    }

    @EventHandler
    public void onPlayerItemHeld(PlayerItemHeldEvent event) {
        Player player = event.getPlayer();
        UUID uuid = player.getUniqueId();

        ItemStack newHand = player.getInventory().getItem(event.getNewSlot());

        // Удача копится только пока слот не меняется.
        if (newPhases.containsKey(uuid) || newLuck.containsKey(uuid)
                || variantOf(player.getInventory().getItem(event.getPreviousSlot())) == DiceRules.Variant.NEW) {
            resetNewChain(uuid);
        }
        var previousHand = player.getInventory().getItem(event.getPreviousSlot());
        if (previousHand != null && previousHand.getType() == Material.MACE
                && variantOf(previousHand) == DiceRules.Variant.NEW) {
            cleanupMace(uuid, true);
        }
        if (newPhases.containsKey(uuid)) {
            if (variantOf(newHand) != DiceRules.Variant.NEW) {
                cleanupNew(uuid);
            }
        }

        if (rollingTasks.containsKey(uuid) && !waitingForHit.containsKey(uuid)) {
            if (!hasD20Lore(newHand)) {
                cleanup(uuid);
                player.sendMessage(ChatColor.RED + "Бафф чара \"Бросок I\" был отменен, так как вы сменили предмет в руке!");
            }
        }
    }

    private void startDiceRoll(Player player) {
        UUID uuid = player.getUniqueId();

        if (playerBossBars.containsKey(uuid)) {
            playerBossBars.get(uuid).removeAll();
            playerBossBars.remove(uuid);
        }

        BossBar bossBar = Bukkit.createBossBar("", BarColor.YELLOW, BarStyle.SOLID);
        bossBar.addPlayer(player);
        bossBar.setVisible(true);
        playerBossBars.put(uuid, bossBar);

        BukkitTask task = new BukkitRunnable() {
            int ticks = 80;
            @Override
            public void run() {
                if (!player.isOnline() || !hasD20Lore(player.getInventory().getItemInMainHand())) {
                    cleanup(uuid);
                    return;
                }

                if (ticks <= 0) {
                    int finalRoll = nextDiceValue(uuid, 20);
                    rollingTasks.remove(uuid);
                    this.cancel();
                    startWaitingForHitPhase(player, bossBar, finalRoll);
                    return;
                }

                double progress = (double) ticks / 80.0;
                bossBar.setProgress(Math.max(0.0, Math.min(1.0, progress)));
                int randomNum = ThreadLocalRandom.current().nextInt(1, 21);
                String color = (ticks % 4 == 0) ? "§e§l" : "§f§l";
                bossBar.setTitle("§f§lВыпало: " + color + "[" + randomNum + "]");

                if (ticks % 4 == 0) {
                    player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.3f, 1.5f);
                }
                ticks -= 2;
            }
        }.runTaskTimer(plugin, 0L, 2L);
        rollingTasks.put(uuid, task);
    }

    private void startWaitingForHitPhase(Player player, BossBar bossBar, int finalRoll) {
        UUID uuid = player.getUniqueId();
        bossBar.setProgress(1.0);
        bossBar.setTitle("§f§lВыпало: §e§l[" + finalRoll + "] §f§lВремя для §e§lУДАРА!");
        waitingForHit.put(uuid, finalRoll);
        player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_CHIME, 0.8f, 1.2f);

        BukkitTask task = new BukkitRunnable() {
            int ticks = 100;
            @Override
            public void run() {
                if (!player.isOnline() || !waitingForHit.containsKey(uuid)) {
                    cleanup(uuid);
                    return;
                }
                if (!hasD20Lore(player.getInventory().getItemInMainHand())) {
                    cleanup(uuid);
                    player.sendMessage(ChatColor.RED + "Бафф чара \"Бросок I\" был отменен, так как вы сменили предмет в руке!");
                    return;
                }
                if (ticks <= 0) {
                    cleanup(uuid);
                    player.sendMessage(ChatColor.RED + "Время для удара истекло!");
                    return;
                }
                double progress = (double) ticks / 100.0;
                bossBar.setProgress(Math.max(0.0, Math.min(1.0, progress)));
                ticks -= 2;
            }
        }.runTaskTimer(plugin, 0L, 2L);
        rollingTasks.put(uuid, task);
    }

    // ===== НОВЫЙ БРОСОК: кубики крутятся в титле (глифы шрифта f8resurs:dice), без текста =====
    private void showDiceTitle(Player player, List<Integer> faces, int glyphBase) {
        StringBuilder glyphs = new StringBuilder();
        for (int face : faces) glyphs.append((char) (face == 0 ? 0xe215 : glyphBase + face));
        Component dice = Component.text(glyphs.toString()).font(Key.key("f8resurs", "dice"));
        player.showTitle(Title.title(dice, Component.empty(),
                Title.Times.times(Duration.ZERO, Duration.ofMillis(400), Duration.ZERO)));
    }

    /** Лица для титла: выпавшие кубы разделены плюсиками, перед крутящимся кубом — тоже плюс. */
    private List<Integer> spinningFaces(List<Integer> landed, boolean spinning, int totalDice, int maxFace) {
        List<Integer> faces = new ArrayList<>();
        for (int i = 0; i < landed.size(); i++) {
            if (i > 0) faces.add(0);
            faces.add(landed.get(i));
        }
        if (spinning) {
            if (!landed.isEmpty() && totalDice > 1) faces.add(0);
            faces.add(ThreadLocalRandom.current().nextInt(1, maxFace + 1));
        }
        return faces;
    }

    /** Ванильный крит: падение, не на земле, полный заряд атаки, без слепоты/лестниц/воды/ездока. */
    private boolean isVanillaCrit(Player player) {
        // Живую проверку оставляем на всякий случай, но главная надежда — снимок
        // прошлого тика: в момент события ванилла заряд уже обнулила.
        float ready = Math.max(player.getCooledAttackStrength(0.5f),
                attackReady.getOrDefault(player.getUniqueId(), 0f));
        return ready > 0.9f
                && player.getFallDistance() > 0f
                && !player.isOnGround()
                && !player.isClimbing()
                && !player.isInWater()
                && player.getVehicle() == null
                && !player.hasPotionEffect(PotionEffectType.BLINDNESS);
    }

    /**
     * Крит для нового броска: меч и топор требуют настоящий ванильный крит,
     * любое другое оружие — любой удар уже считается критом.
     */
    private boolean countsAsCrit(Player attacker, ItemStack hand) {
        if (!DiceRules.needsVanillaCrit(hand.getType().name())) return true;
        return isVanillaCrit(attacker);
    }

    /** Следующее значение кости: очередь из /d20, иначе последнее из неё, иначе случайно (1..maxFace). */
    private int nextDiceValue(UUID uuid, int maxFace) {
        var queue = diceQueue.get(uuid);
        Integer value = null;
        if (queue != null && !queue.isEmpty()) {
            value = queue.pollFirst();
            lastDice.put(uuid, value);
        } else {
            value = lastDice.get(uuid);
        }
        if (value == null) return ThreadLocalRandom.current().nextInt(1, maxFace + 1);
        return Math.min(value, maxFace);
    }

    /** База глифов шрифта по оружию: булава — свой ряд, топор — свой, остальные — общий. */
    private int glyphBaseOf(ItemStack hand) {
        String name = hand.getType().name();
        if (name.equals("MACE")) return 0xe220;
        if (name.endsWith("_AXE")) return 0xe230;
        return 0xe200;
    }

    private void startNewRoll(Player player, int diceCount) {
        UUID uuid = player.getUniqueId();
        cleanupNew(uuid);
        newNextDice.remove(uuid);
        var held = player.getInventory().getItemInMainHand();
        final int diceMax = held == null ? 20 : DiceRules.maxFace(held.getType().name());
        final int glyphBase = held == null ? 0xe200 : glyphBaseOf(held);
        newPhases.put(uuid, DiceRules.Phase.ROLLING);
        List<Integer> landed = new ArrayList<>();
        newRollValues.put(uuid, landed);
        int dice = Math.max(1, diceCount);
        newRolledDice.put(uuid, dice);
        showDiceTitle(player, spinningFaces(landed, true, dice, diceMax), glyphBase);

        BukkitTask task = new BukkitRunnable() {
            int spinTicks = NEW_ROLL_TICKS;
            int readyTicks = NEW_READY_TICKS;

            @Override
            public void run() {
                if (!player.isOnline()
                        || variantOf(player.getInventory().getItemInMainHand()) != DiceRules.Variant.NEW) {
                    cleanupNew(uuid);
                    resetNewChain(uuid);
                    return;
                }
                if (newPhases.get(uuid) == DiceRules.Phase.ROLLING) {
                    spinTicks -= 2;
                    if (spinTicks <= 0) {
                        int raw = nextDiceValue(uuid, diceMax);
                        int luck = newLuck.getOrDefault(uuid, 0);
                        int effective = DiceRules.effectiveRoll(raw, luck, diceMax);
                        landed.add(effective);
                        if (effective == diceMax) {
                            newLuck.remove(uuid);
                        } else if (DiceRules.luckGain(raw) > 0) {
                            newLuck.put(uuid, luck + DiceRules.luckGain(raw));
                        }
                        if (landed.size() >= dice) {
                            newPhases.put(uuid, DiceRules.Phase.READY);
                            showDiceTitle(player, spinningFaces(landed, false, dice, diceMax), glyphBase);
                            player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_CHIME, 0.8f, 1.2f);
                        } else {
                            // Следующий куб комбо крутится сразу за предыдущим.
                            spinTicks = NEW_ROLL_TICKS;
                            showDiceTitle(player, spinningFaces(landed, true, dice, diceMax), glyphBase);
                        }
                        return;
                    }
                    showDiceTitle(player, spinningFaces(landed, true, dice, diceMax), glyphBase);
                    if (spinTicks % 4 == 0) {
                        player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.3f, 1.5f);
                    }
                    return;
                }
                // READY: показываем выпавшие кубы, ждём удар 5 секунд.
                readyTicks -= 2;
                if (readyTicks <= 0) {
                    cleanupNew(uuid);
                    resetNewChain(uuid);
                    return;
                }
                showDiceTitle(player, spinningFaces(landed, false, dice, diceMax), glyphBase);
            }
        }.runTaskTimer(plugin, 2L, 2L);
        newTasks.put(uuid, task);
    }

    private void cleanupNew(UUID uuid) {
        newPhases.remove(uuid);
        newRollValues.remove(uuid);
        newRolledDice.remove(uuid);
        BukkitTask task = newTasks.remove(uuid);
        if (task != null) task.cancel();
        Player player = Bukkit.getPlayer(uuid);
        if (player != null && player.isOnline()) player.clearTitle();
    }

    /** Удача и комбо-цепочка живут только пока оружие в руке и слот не менялся. */
    private void resetNewChain(UUID uuid) {
        newLuck.remove(uuid);
        newNextDice.remove(uuid);
    }

    // ===== НОВЫЙ БРОСОК: трата готовых кубов (первый сразу, эхо — +1 и +3 секунды) =====
    private void applyNewSpend(Player attacker, EntityDamageByEntityEvent event, double baseDamage, List<Integer> values) {
        if (!(event.getEntity() instanceof LivingEntity victim)) return;
        int first = values.get(0);
        if (first == 1) {
            event.setCancelled(true);
            newFailEffects(attacker, victim);
        } else {
            event.setDamage(baseDamage * DiceRules.multiplier(first));
            newHitEffects(attacker, victim, first);
        }
        UUID victimId = victim.getUniqueId();
        for (int i = 1; i < values.size(); i++) {
            int roll = values.get(i);
            plugin.getServer().getScheduler().runTaskLater(plugin,
                    () -> applyEcho(attacker, victimId, baseDamage, roll, values.size()),
                    DiceRules.echoDelayTicks(i));
        }
    }

    /**
     * Эхо-куб: заново наносит исходный урон хита × свой множитель, ослабленный
     * по числу кубов в броске (двойные — вдвое, тройные — втрое).
     */
    private void applyEcho(Player attacker, UUID victimId, double baseDamage, int roll, int totalDice) {
        var entity = Bukkit.getEntity(victimId);
        if (!(entity instanceof LivingEntity victim) || victim.isDead() || !victim.isValid()) return;
        if (roll == 1) {
            victim.getWorld().spawnParticle(Particle.LARGE_SMOKE, victim.getLocation().add(0, 1, 0), 30, .3, .4, .3, .02);
            return;
        }
        if (attacker.isOnline()) newHitEffects(attacker, victim, roll);
        echoing.add(victimId);
        try {
            victim.damage(baseDamage * DiceRules.multiplier(roll) / Math.max(1, totalDice), attacker);
        } catch (RuntimeException ignored) {
        } finally {
            echoing.remove(victimId);
        }
    }

    /** Спец-эффекты нового броска по числу (без сообщений в чат). */
    private void newHitEffects(Player attacker, LivingEntity victim, int roll) {
        if (roll == 20 && victim instanceof Player victimPlayer && adaptationPlugin != null) {
            adaptationPlugin.breakAdaptation(victimPlayer);
        }
        Sound hitSound;
        Particle particle;
        int particleCount;
        if (roll <= 5) {
            hitSound = Sound.ENTITY_SLIME_ATTACK;
            particle = Particle.ASH;
            particleCount = 65;
        } else if (roll <= 9) {
            hitSound = Sound.ITEM_SHIELD_BLOCK;
            particle = Particle.WHITE_SMOKE;
            particleCount = 50;
        } else if (roll <= 13) {
            hitSound = Sound.BLOCK_ANVIL_PLACE;
            particle = Particle.CRIT;
            particleCount = 18;
        } else if (roll <= 17) {
            hitSound = Sound.ITEM_SHIELD_BREAK;
            particle = Particle.LAVA;
            particleCount = 20;
            attacker.getWorld().playSound(attacker.getLocation(), Sound.ENTITY_PLAYER_ATTACK_STRONG, 1f, 1.2f);
        } else if (roll <= 19) {
            hitSound = Sound.ENTITY_DRAGON_FIREBALL_EXPLODE;
            particle = Particle.FLAME;
            particleCount = 30;
        } else {
            hitSound = Sound.ENTITY_LIGHTNING_BOLT_THUNDER;
            particle = Particle.SOUL_FIRE_FLAME;
            particleCount = 45;
            attacker.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 80, 1));
            attacker.getWorld().playSound(attacker.getLocation(), Sound.ENTITY_GENERIC_EXPLODE, 0.8f, 1.1f);
            attacker.getWorld().playSound(attacker.getLocation(), Sound.BLOCK_BELL_USE, 0.5f, 1.6f);
            victim.getWorld().spawnParticle(Particle.SOUL_FIRE_FLAME, victim.getLocation().add(0, 1, 0), 45, .4, .6, .4, .05);
            victim.getWorld().spawnParticle(Particle.LAVA, victim.getLocation().add(0, 1, 0), 35, .3, .5, .3, .1);
            Vector launchDirection = victim.getLocation().toVector().subtract(attacker.getLocation().toVector());
            if (launchDirection.lengthSquared() == 0) {
                launchDirection = new Vector(1, 0, 0);
            } else {
                launchDirection.normalize();
            }
            launchDirection.setY(1.25);
            launchDirection.setX(launchDirection.getX() * 1.1);
            launchDirection.setZ(launchDirection.getZ() * 1.1);
            final Vector finalVector = launchDirection.clone();
            final LivingEntity finalVictim = victim;
            plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                if (!finalVictim.isDead()) {
                    finalVictim.setVelocity(new Vector(0, 0, 0));
                    finalVictim.setVelocity(finalVector);
                }
            }, 1L);
            new BukkitRunnable() {
                int timer = 30;
                @Override
                public void run() {
                    if (finalVictim.isDead() || timer <= 0 || finalVictim.isOnGround()) {
                        this.cancel();
                        return;
                    }
                    finalVictim.getWorld().spawnParticle(Particle.EXPLOSION, finalVictim.getLocation().add(0, .8, 0), 2, .1, .1, .1, 0);
                    timer -= 2;
                }
            }.runTaskTimer(plugin, 2L, 2L);
        }
        attacker.getWorld().playSound(attacker.getLocation(), hitSound, 1f, 1.2f);
        victim.getWorld().spawnParticle(particle, victim.getLocation().add(0, 1, 0), particleCount, .4, .5, .4, .05);
        if (roll >= 18) {
            victim.setFireTicks(60);
        }
    }

    /** Критический провал нового броска (без сообщений в чат). */
    private void newFailEffects(Player attacker, LivingEntity victim) {
        attacker.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 40, 0));
        attacker.getWorld().playSound(attacker.getLocation(), Sound.ENTITY_ZOMBIE_ATTACK_IRON_DOOR, 1f, 1.2f);
        attacker.getWorld().playSound(attacker.getLocation(), Sound.ITEM_SHIELD_BREAK, 0.8f, 0.7f);
        attacker.getWorld().playSound(attacker.getLocation(), Sound.BLOCK_GLASS_BREAK, 0.6f, 1.5f);
        victim.getWorld().spawnParticle(Particle.EXPLOSION_EMITTER, victim.getLocation().add(0, 1, 0), 2, .1, .1, .1, 0);
        victim.getWorld().spawnParticle(Particle.LARGE_SMOKE, victim.getLocation().add(0, 1, 0), 85, .5, .6, .5, .03);
    }

    // ===== НОВЫЙ БРОСОК: булава — кубы от высоты падения (1–6), после удара в чат уходит сумма =====
    private void tickMaceFall(Player player) {
        var hand = player.getInventory().getItemInMainHand();
        if (hand == null || hand.getType() != Material.MACE || variantOf(hand) != DiceRules.Variant.NEW) return;
        UUID uuid = player.getUniqueId();
        if (player.isOnGround()) {
            maceFallAdded.remove(uuid);
            return;
        }
        if (player.getFallDistance() <= 0) return;
        int desired = Math.min(6, (int) (player.getFallDistance() / 3));
        int added = maceFallAdded.getOrDefault(uuid, 0);
        if (desired <= added) return;
        maceFallAdded.put(uuid, desired);
        int total = maceValues.getOrDefault(uuid, List.of()).size() + macePending.getOrDefault(uuid, 0);
        int add = Math.min(desired - added, Math.max(0, 6 - total));
        if (add <= 0) return;
        macePending.merge(uuid, add, Integer::sum);
        if (!maceTasks.containsKey(uuid)) startMaceSpin(player);
    }

    private void startMaceSpin(Player player) {
        UUID uuid = player.getUniqueId();
        List<Integer> landed = maceValues.computeIfAbsent(uuid, k -> new ArrayList<>());
        newPhases.put(uuid, DiceRules.Phase.ROLLING);
        showMaceTitle(player);
        BukkitTask task = new BukkitRunnable() {
            int spinTicks = NEW_ROLL_TICKS;

            @Override
            public void run() {
                var hand = player.getInventory().getItemInMainHand();
                if (!player.isOnline() || hand == null || hand.getType() != Material.MACE
                        || variantOf(hand) != DiceRules.Variant.NEW) {
                    cleanupMace(uuid, true);
                    return;
                }
                int pending = macePending.getOrDefault(uuid, 0);
                if (pending > 0) {
                    newPhases.put(uuid, DiceRules.Phase.ROLLING);
                    spinTicks -= 2;
                    if (spinTicks <= 0) {
                        landed.add(nextDiceValue(uuid, 6));
                        macePending.put(uuid, pending - 1);
                        spinTicks = NEW_ROLL_TICKS;
                        if (pending - 1 == 0) {
                            newPhases.remove(uuid);
                            player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_CHIME, 0.8f, 1.2f);
                        }
                    } else if (spinTicks % 4 == 0) {
                        player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.3f, 1.5f);
                    }
                    showMaceTitle(player);
                    return;
                }
                newPhases.remove(uuid);
                if (landed.isEmpty()) {
                    cleanupMace(uuid, false);
                    return;
                }
                showMaceTitle(player);
            }
        }.runTaskTimer(plugin, 2L, 2L);
        maceTasks.put(uuid, task);
    }

    private void showMaceTitle(Player player) {
        UUID uuid = player.getUniqueId();
        List<Integer> landed = maceValues.getOrDefault(uuid, List.of());
        int pending = macePending.getOrDefault(uuid, 0);
        showDiceTitle(player, spinningFaces(landed, pending > 0, landed.size() + pending, 6), 0xe220);
    }

    /** Удар булавой тратит выпавшие кубы разом: атакующему в чат уходит только сумма, без текста. */
    private void spendMace(Player attacker, UUID uuid) {
        List<Integer> landed = maceValues.get(uuid);
        if (landed == null || landed.isEmpty()) return;
        int sum = 0;
        for (int value : landed) sum += value;
        landed.clear();
        attacker.sendMessage(Integer.toString(sum));
    }

    private void cleanupMace(UUID uuid, boolean clearLanded) {
        BukkitTask task = maceTasks.remove(uuid);
        if (task != null) task.cancel();
        newPhases.remove(uuid);
        macePending.remove(uuid);
        maceFallAdded.remove(uuid);
        if (clearLanded) maceValues.remove(uuid);
        Player player = Bukkit.getPlayer(uuid);
        if (player != null && player.isOnline()) player.clearTitle();
    }

    private void applyDiceEffects(Player attacker, EntityDamageByEntityEvent event, int roll) {
        if (!(event.getEntity() instanceof LivingEntity)) {
            return;
        }

        final LivingEntity victim = (LivingEntity) event.getEntity();

        // ===== КРИТИЧЕСКАЯ УДАЧА (20) — ЛОМАЕМ АДАПТАЦИЮ ВРАГА =====
        if (roll == 20 && victim instanceof Player) {
            Player victimPlayer = (Player) victim;
            if (adaptationPlugin != null) {
                adaptationPlugin.breakAdaptation(victimPlayer);
            }
        }

        // ===== ОСТАЛЬНАЯ ЛОГИКА (как была) =====
        if (roll == 1) {
            event.setCancelled(true);
            attacker.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 40, 0));
            attacker.getWorld().playSound(attacker.getLocation(), Sound.ENTITY_ZOMBIE_ATTACK_IRON_DOOR, 1f, 1.2f);
            attacker.getWorld().playSound(attacker.getLocation(), Sound.ITEM_SHIELD_BREAK, 0.8f, 0.7f);
            attacker.getWorld().playSound(attacker.getLocation(), Sound.BLOCK_GLASS_BREAK, 0.6f, 1.5f);

            victim.getWorld().spawnParticle(Particle.EXPLOSION_EMITTER, victim.getLocation().add(0, 1, 0), 2, 0.1, 0.1, 0.1, 0);
            victim.getWorld().spawnParticle(Particle.LARGE_SMOKE, victim.getLocation().add(0, 1, 0), 85, 0.5, 0.6, 0.5, 0.03);

            attacker.sendMessage("§c§lКРИТИЧЕСКИЙ ПРОВАЛ! Текущий удар нанес 0 урона.");
            return;
        }

        double multiplier;
        Sound hitSound;
        Particle particle;
        int particleCount;

        if (roll <= 5) {
            multiplier = 0.50;
            hitSound = Sound.ENTITY_SLIME_ATTACK;
            particle = Particle.ASH;
            particleCount = 65;
        } else if (roll <= 9) {
            multiplier = 0.75;
            hitSound = Sound.ITEM_SHIELD_BLOCK;
            particle = Particle.WHITE_SMOKE;
            particleCount = 50;
        } else if (roll <= 13) {
            multiplier = 1.50;
            hitSound = Sound.BLOCK_ANVIL_PLACE;
            particle = Particle.CRIT;
            particleCount = 18;
        } else if (roll <= 17) {
            multiplier = 2.00;
            hitSound = Sound.ITEM_SHIELD_BREAK;
            particle = Particle.LAVA;
            particleCount = 20;
            attacker.getWorld().playSound(attacker.getLocation(), Sound.ENTITY_PLAYER_ATTACK_STRONG, 1f, 1.2f);
        } else if (roll <= 19) {
            multiplier = 2.50;
            hitSound = Sound.ENTITY_DRAGON_FIREBALL_EXPLODE;
            particle = Particle.FLAME;
            particleCount = 30;
        } else {
            // roll == 20 — уже обработали выше
            multiplier = 4.00;
            hitSound = Sound.ENTITY_LIGHTNING_BOLT_THUNDER;
            particle = Particle.SOUL_FIRE_FLAME;
            particleCount = 45;

            attacker.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 80, 1));
            attacker.getWorld().playSound(attacker.getLocation(), Sound.ENTITY_GENERIC_EXPLODE, 0.8f, 1.1f);
            attacker.getWorld().playSound(attacker.getLocation(), Sound.BLOCK_BELL_USE, 0.5f, 1.6f);

            victim.getWorld().spawnParticle(Particle.SOUL_FIRE_FLAME, victim.getLocation().add(0, 1, 0), 45, 0.4, 0.6, 0.4, 0.05);
            victim.getWorld().spawnParticle(Particle.LAVA, victim.getLocation().add(0, 1, 0), 35, 0.3, 0.5, 0.3, 0.1);

            Vector launchDirection = victim.getLocation().toVector().subtract(attacker.getLocation().toVector());
            if (launchDirection.lengthSquared() == 0) {
                launchDirection = new Vector(1, 0, 0);
            } else {
                launchDirection.normalize();
            }

            launchDirection.setY(1.25);
            launchDirection.setX(launchDirection.getX() * 1.1);
            launchDirection.setZ(launchDirection.getZ() * 1.1);

            final Vector finalVector = new Vector(launchDirection.getX(), launchDirection.getY(), launchDirection.getZ());
            final JavaPlugin finalPlugin = this.plugin;
            final LivingEntity finalVictim = victim;

            finalPlugin.getServer().getScheduler().runTaskLater(finalPlugin, new Runnable() {
                @Override
                public void run() {
                    if (!finalVictim.isDead()) {
                        finalVictim.setVelocity(new Vector(0, 0, 0));
                        finalVictim.setVelocity(finalVector);
                    }
                }
            }, 1L);

            // ВАЖНО: отменяем ТОЛЬКО этот таймер, а не все задачи плагина.
            // Раньше здесь был Bukkit.getScheduler().cancelTasks(...), который
            // гасил вообще все таймеры (адаптацию, откат, отравление, нотные блоки).
            new BukkitRunnable() {
                int timer = 30;
                @Override
                public void run() {
                    if (finalVictim.isDead() || timer <= 0 || finalVictim.isOnGround()) {
                        this.cancel();
                        return;
                    }
                    finalVictim.getWorld().spawnParticle(Particle.EXPLOSION, finalVictim.getLocation().add(0, 0.8, 0), 2, 0.1, 0.1, 0.1, 0.01);
                    timer -= 2;
                }
            }.runTaskTimer(finalPlugin, 2L, 2L);

            attacker.sendMessage("§e§lБОЖЕСТВЕННОЕ ВЕЗЕНИЕ! Мощная взрывная волна откинула врага, Скорость II и х4.0 урон!");

            event.setDamage(event.getDamage() * multiplier);

            if (roll >= 18) {
                victim.setFireTicks(60);
            }
            return;
        }

        event.setDamage(event.getDamage() * multiplier);
        attacker.getWorld().playSound(attacker.getLocation(), hitSound, 1f, 1.2f);
        victim.getWorld().spawnParticle(particle, victim.getLocation().add(0, 1, 0), particleCount, 0.4, 0.5, 0.4, 0.05);

        if (roll >= 18) {
            victim.setFireTicks(60);
        }
    }

    private void cleanup(UUID uuid) {
        waitingForHit.remove(uuid);
        if (rollingTasks.containsKey(uuid)) {
            BukkitTask task = rollingTasks.get(uuid);
            if (task != null) {
                task.cancel();
            }
            rollingTasks.remove(uuid);
        }
        if (playerBossBars.containsKey(uuid)) {
            BossBar bossBar = playerBossBars.get(uuid);
            if (bossBar != null) {
                bossBar.removeAll();
            }
            playerBossBars.remove(uuid);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        cleanup(event.getPlayer().getUniqueId());
        cleanupNew(event.getPlayer().getUniqueId());
        attackReady.remove(event.getPlayer().getUniqueId());
        resetNewChain(event.getPlayer().getUniqueId());
        diceQueue.remove(event.getPlayer().getUniqueId());
        lastDice.remove(event.getPlayer().getUniqueId());
        cleanupMace(event.getPlayer().getUniqueId(), true);
    }

    public void disable() {
        for (UUID uuid : new ArrayList<>(playerBossBars.keySet())) {
            cleanup(uuid);
        }
        for (UUID uuid : new ArrayList<>(newTasks.keySet())) {
            cleanupNew(uuid);
        }
        if (readyTask != null) {
            readyTask.cancel();
            readyTask = null;
        }
        attackReady.clear();
        for (UUID uuid : new ArrayList<>(newLuck.keySet())) {
            resetNewChain(uuid);
        }
        echoing.clear();
        diceQueue.clear();
        lastDice.clear();
        for (UUID uuid : new ArrayList<>(maceTasks.keySet())) {
            cleanupMace(uuid, false);
        }
        activeCheaters.clear();
        cheatCooldowns.clear();
    }
}
