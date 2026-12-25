package com.yourserver.adaptation;

import java.util.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Block;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.inventory.*;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.*;
import org.bukkit.util.Vector;

final class Resin implements Listener {
    private static final String BASE = "dried_resin_block";
    private static final String HIDDEN = BASE + "_hidden";
    private static final String FULL = BASE + "_with_loot";
    private final AdaptationPlugin plugin;
    private final Random random = new Random();
    private final NamespacedKey itemKey, owner, counter, silk;
    private ResinLoot loot;

    Resin(AdaptationPlugin plugin) {
        this.plugin = plugin;
        itemKey = new NamespacedKey(plugin, "resin_variant");
        owner = new NamespacedKey(plugin, "resin_owner");
        counter = new NamespacedKey(plugin, "resin_hostiles");
        silk = new NamespacedKey(plugin, "resin_silk");
        reload();
        var recipeKey = new NamespacedKey(plugin, "chisel");
        Bukkit.removeRecipe(recipeKey);
        Bukkit.addRecipe(new ShapedRecipe(recipeKey, chisel()).shape("  I", " N ", "S  ")
                .setIngredient('I', Material.IRON_INGOT).setIngredient('N', Material.IRON_NUGGET)
                .setIngredient('S', Material.STICK));
        for (String id : List.of(BASE, HIDDEN, FULL)) {
            var key = new NamespacedKey(plugin, id);
            Bukkit.removeRecipe(key);
            Bukkit.addRecipe(new FurnaceRecipe(key, new ItemStack(Material.RESIN_CLUMP),
                    furnaceInput(id), .1f, 200));
        }
    }

    private RecipeChoice furnaceInput(String id) {
        var current = item(id);
        if (!FULL.equals(id)) return new RecipeChoice.ExactChoice(current);
        // Pre-update exposed items still have the old name, and furnace inputs match exactly.
        var legacy = current.clone();
        var meta = legacy.getItemMeta();
        meta.itemName(Component.text("Блок засохшей смолы").decoration(TextDecoration.ITALIC, false));
        legacy.setItemMeta(meta);
        return new RecipeChoice.ExactChoice(current, legacy);
    }

    void reload() {
        try {
            loot = new ResinLoot(plugin.getConfig().getConfigurationSection("resin"));
        } catch (RuntimeException error) {
            plugin.getLogger().log(java.util.logging.Level.WARNING, "Ошибка resin-loot.yml", error);
        }
    }

    ItemStack chisel() {
        var stack = new ItemStack(Material.IRON_PICKAXE);
        var meta = (org.bukkit.inventory.meta.Damageable) stack.getItemMeta();
        meta.setMaxDamage(128);
        meta.itemName(Component.text("Стамеска").decoration(TextDecoration.ITALIC, false));
        meta.setItemModel(new NamespacedKey("f8resurs", "chisel"));
        meta.getPersistentDataContainer().set(itemKey, PersistentDataType.STRING, "chisel");
        stack.setItemMeta(meta);
        return stack;
    }

    private boolean chisel(ItemStack stack) {
        return stack != null && stack.getType() == Material.IRON_PICKAXE && stack.hasItemMeta()
                && "chisel".equals(stack.getItemMeta().getPersistentDataContainer().get(itemKey, PersistentDataType.STRING));
    }

    @EventHandler(ignoreCancelled = true)
    public void enchant(org.bukkit.event.enchantment.EnchantItemEvent event) {
        if (chisel(event.getItem())) event.getEnchantsToAdd().remove(Enchantment.SILK_TOUCH);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void anvil(org.bukkit.event.inventory.PrepareAnvilEvent event) {
        if (chisel(event.getResult()) && event.getResult().containsEnchantment(Enchantment.SILK_TOUCH)) event.setResult(null);
    }

    private ItemStack item(String id) {
        ItemStack stack = new ItemStack(Material.CALCITE);
        var meta = stack.getItemMeta();
        meta.itemName(Component.text(BASE.equals(id) ? "Блок засохшей смолы" : "Блок странной смолы").decoration(TextDecoration.ITALIC, false));
        meta.setItemModel(new NamespacedKey("f8resurs", HIDDEN.equals(id) ? BASE : id));
        meta.getPersistentDataContainer().set(itemKey, PersistentDataType.STRING, id);
        stack.setItemMeta(meta);
        return stack;
    }

    ItemStack item(boolean sealed) {
        return item(sealed ? HIDDEN : BASE);
    }

    /** Раскрытая странная смола (для меню /f8). */
    ItemStack revealedBlock() {
        return item(FULL);
    }

    private NamespacedKey marker(Block b) {
        return new NamespacedKey(plugin, "resin_" + (b.getX() & 15) + "_" + b.getY() + "_" + (b.getZ() & 15));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void place(BlockPlaceEvent e) {
        var stack = e.getItemInHand();
        if (stack.getType() != Material.CALCITE) return;
        String id = stack.getItemMeta().getPersistentDataContainer().get(itemKey, PersistentDataType.STRING);
        if (!BASE.equals(id) && !FULL.equals(id) && !HIDDEN.equals(id)) return;
        Block b = e.getBlockPlaced();
        String axis = switch (e.getBlockAgainst().getFace(b)) {
            case EAST, WEST -> "_x";
            case NORTH, SOUTH -> "_z";
            default -> "";
        };
        String key = "f8resurs:" + id + axis;
        if (!e.canBuild() || !CraftEngineSupport.registered(key) || !CraftEngineSupport.place(b, key)) {
            e.setCancelled(true);
            e.getPlayer().sendMessage("§cНе удалось установить " + key + ". Проверьте пак CraftEngine.");
            return;
        }
        var player = e.getPlayer();
        if (b.getWorld().getEnvironment() == World.Environment.NETHER) {
            var data = b.getChunk().getPersistentDataContainer();
            data.remove(marker(b));
            if (!BASE.equals(id) && player.getPersistentDataContainer().has(silk))
                data.set(marker(b), PersistentDataType.STRING, player.getUniqueId().toString());
        }
        player.sendBlockChange(b.getLocation(), b.getBlockData());
        b.getWorld().playSound(b.getLocation(), Sound.BLOCK_DEEPSLATE_PLACE, 1f, .8f);
    }

    static String variant(String id) {
        if (id == null || !id.startsWith("f8resurs:" + BASE)) return null;
        // _l0.._l7 — следы прежнего случайного вида: такие блоки считаем обычными.
        String name = id.substring("f8resurs:".length())
                .replaceFirst("_l[0-7]$", "").replaceFirst("_[xz]$", "");
        return BASE.equals(name) || HIDDEN.equals(name) || FULL.equals(name) ? name : null;
    }

    private void dust(Block b, Sound sound) {
        var center = b.getLocation().add(.5,.5,.5);
        var gray = new Particle.DustOptions(Color.fromRGB(205,205,205), 1f);
        for (int axis = 0; axis < 3; axis++) {
            for (int side : new int[]{-1,1}) {
                for (int i = 0; i < 7; i++) {
                    double u = random.nextDouble() - .5, v = random.nextDouble() - .5;
                    var point = center.clone().add(axis == 0 ? side * .53 : u,
                            axis == 1 ? side * .53 : axis == 0 ? u : v, axis == 2 ? side * .53 : v);
                    b.getWorld().spawnParticle(Particle.DUST, point, 1,0,0,0,0,gray);
                }
            }
        }
        b.getWorld().playSound(center, sound, 1f, 1f);
    }

    private void reveal(Block b, String id, Player player, EquipmentSlot hand) {
        String exposed = id.replace(HIDDEN, FULL);
        if (!CraftEngineSupport.registered(exposed) || !CraftEngineSupport.place(b, exposed)) return;
        dust(b, Sound.BLOCK_DEEPSLATE_BREAK);
        player.sendBlockChange(b.getLocation(), b.getBlockData());
        if (player.getGameMode() == GameMode.SURVIVAL) wear(player, hand);
    }

    /** Wears the chisel down by one use, breaking it out loud instead of silently vanishing. */
    private void wear(Player player, EquipmentSlot hand) {
        var inventory = player.getInventory();
        ItemStack tool = inventory.getItem(hand);
        if (tool == null || tool.getType().isAir()) return;
        var meta = tool.getItemMeta();
        if (!(meta instanceof org.bukkit.inventory.meta.Damageable wear)) {
            inventory.setItem(hand, tool.damage(1, player));
            return;
        }
        int max = wear.getMaxDamage();
        int damage = wear.getDamage();
        if (max <= 0 || damage + 1 < max) {
            inventory.setItem(hand, tool.damage(1, player));
            return;
        }
        var at = player.getEyeLocation().add(player.getLocation().getDirection().multiply(.45)).subtract(0, .25, 0);
        player.getWorld().playSound(at, Sound.ENTITY_ITEM_BREAK, 1f, .9f);
        player.getWorld().spawnParticle(Particle.ITEM, at, 14, .16, .16, .16, .04, tool);
        inventory.setItem(hand, null);
        player.sendActionBar(Component.text("Стамеска сломалась").decoration(TextDecoration.ITALIC, false));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void uncover(org.bukkit.event.player.PlayerInteractEvent event) {
        if (event.getAction() != org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK || !chisel(event.getItem())
                || event.getHand() == null || event.useItemInHand() == Event.Result.DENY) return;
        Player player = event.getPlayer();
        if (player.getGameMode() != GameMode.SURVIVAL && player.getGameMode() != GameMode.CREATIVE) return;
        Block b = event.getClickedBlock();
        String id = CraftEngineSupport.idAt(b);
        if (!HIDDEN.equals(variant(id))) return;
        event.setCancelled(true);
        player.swingHand(event.getHand());
        reveal(b, id, player, event.getHand());
    }

    private void blast(List<Block> blocks) {
        for (var iterator = blocks.iterator(); iterator.hasNext();) {
            Block b = iterator.next();
            String name = variant(CraftEngineSupport.idAt(b));
            if (name == null) continue;
            iterator.remove();
            if (!CraftEngineSupport.remove(b)) continue;
            if (b.getWorld().getEnvironment() == World.Environment.NETHER)
                b.getChunk().getPersistentDataContainer().remove(marker(b));
            b.getWorld().dropItemNaturally(b.getLocation(), BASE.equals(name) ? item(BASE) : new ItemStack(Material.RESIN_CLUMP));
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void explode(org.bukkit.event.entity.EntityExplodeEvent event) { blast(event.blockList()); }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void explode(org.bukkit.event.block.BlockExplodeEvent event) { blast(event.blockList()); }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void mine(BlockBreakEvent e) {
        Block b = e.getBlock();
        String id = CraftEngineSupport.idAt(b);
        String variant = variant(id);
        if (variant == null) return;
        Player player = e.getPlayer();
        ItemStack tool = player.getInventory().getItemInMainHand();
        boolean careful = chisel(tool);
        boolean creative = player.getGameMode() == GameMode.CREATIVE;
        boolean pick = switch (tool.getType()) {
            case IRON_PICKAXE, DIAMOND_PICKAXE, NETHERITE_PICKAXE -> true;
            default -> false;
        };
        if (!creative && !pick) { e.setCancelled(true); return; }
        boolean sealed = !careful && tool.containsEnchantment(Enchantment.SILK_TOUCH);
        if (!creative && HIDDEN.equals(variant) && !sealed) {
            e.setCancelled(true);
            reveal(b, id, player, EquipmentSlot.HAND);
            return;
        }
        boolean open = FULL.equals(variant) && !sealed;
        boolean drops = e.isDropItems() && !creative;
        if (open && loot == null && drops) { e.setCancelled(true); return; }
        e.setDropItems(false);
        if (!CraftEngineSupport.remove(b)) { e.setCancelled(true); return; }
        var chunk = b.getChunk().getPersistentDataContainer();
        boolean imported = b.getWorld().getEnvironment() == World.Environment.NETHER
                && player.getUniqueId().toString().equals(chunk.get(marker(b), PersistentDataType.STRING));
        if (b.getWorld().getEnvironment() == World.Environment.NETHER) chunk.remove(marker(b));
        if (!drops) return;
        Location at = b.getLocation().add(.5, .04, .5);
        if (!open) {
            if (!BASE.equals(variant)) player.getPersistentDataContainer().set(silk, PersistentDataType.BYTE, (byte)1);
            b.getWorld().dropItemNaturally(at, item(variant));
            return;
        }
        int luck = tool.getEnchantmentLevel(Enchantment.FORTUNE);
        var roll = loot.roll(random, luck, b.getY(), careful);
        int bonus = loot.bonus(random);
        if (bonus > 0) b.getWorld().dropItemNaturally(at, new ItemStack(Material.RESIN_CLUMP, bonus));
        dust(b, Sound.BLOCK_DISPENSER_DISPENSE);
        Set<String> awards = new HashSet<>();
        awards.add("capsule");
        if (roll.creature() == null) {
            roll.items().forEach((type, n) -> b.getWorld().dropItemNaturally(at, new ItemStack(type, n)));
            if (roll.crushedSkull()) awards.add("barbarian");
            if (roll.pool().equals("junk")) awards.add("junk");
            if (roll.count() == 8 && roll.items().size() == 3) awards.add("eight");
        } else {
            int hostiles = 0;
            at.getWorld().spawnParticle(Particle.BLOCK, at.clone().add(0,.4,0), 36,.28,.3,.28,.1,Material.RESIN_BLOCK.createBlockData());
            at.getWorld().playSound(at, Sound.BLOCK_DEEPSLATE_BREAK, 1f, 1.3f);
            for (int i = 0; i < roll.count(); i++) {
                LivingEntity mob = release(at, roll.creature(), player, careful);
                if (!mob.isValid()) continue;
                if (imported) awards.add("invasive");
                if (mob instanceof Monster || roll.creature() == ResinLoot.Creature.KILLER) hostiles++;
            }
            if (hostiles > 0) {
                var data = player.getPersistentDataContainer();
                int total = data.getOrDefault(counter, PersistentDataType.INTEGER, 0) + hostiles;
                data.set(counter, PersistentDataType.INTEGER, total);
                if (total >= 10) awards.add("doors");
                if (hostiles == 4 && luck == 3) awards.add("luck");
            }
        }
        plugin.profileManager().resinAwards(player, awards);
    }

    private LivingEntity release(Location at, ResinLoot.Creature kind, Player player, boolean careful) {
        Class<? extends LivingEntity> type = switch (kind) {
            case CAVE_SPIDER -> CaveSpider.class;
            case SPIDER -> Spider.class;
            case SILVERFISH -> Silverfish.class;
            case ZOMBIE, JOCKEY -> Zombie.class;
            case CHICKEN -> Chicken.class;
            case SLIME -> Slime.class;
            case RABBIT, KILLER -> Rabbit.class;
            case FOX -> Fox.class;
            case BAT -> Bat.class;
        };
        boolean jockey = kind == ResinLoot.Creature.JOCKEY;
        var mob = at.getWorld().spawn(at, type, org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason.CUSTOM, false, entity -> {
            if (entity instanceof Rabbit rabbit) rabbit.setRabbitType(kind == ResinLoot.Creature.KILLER ? Rabbit.Type.THE_KILLER_BUNNY : Rabbit.Type.BROWN);
            if (entity instanceof Slime slime) slime.setSize(1);
            if (entity instanceof Zombie zombie) zombie.setBaby(true);
            if (entity instanceof Ageable baby && !(entity instanceof Rabbit)) baby.setBaby();
            if (entity.getEquipment() != null) entity.getEquipment().clear();
            var scale = entity.getAttribute(Attribute.SCALE);
            if (scale != null) scale.setBaseValue(Math.min(1, (jockey ? .46 : .9) / Math.max(entity.getHeight(), entity.getWidth())));
            entity.getPersistentDataContainer().set(owner, PersistentDataType.STRING, player.getUniqueId().toString());
            entity.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, careful ? 50 : 5, 2));
        });
        LivingEntity moving = mob;
        if (jockey && mob.isValid()) {
            var bird = at.getWorld().spawn(at, Chicken.class, chicken -> chicken.setBaby());
            if (bird.isValid() && bird.addPassenger(mob)) moving = bird;
            else bird.remove();
        }
        moving.setVelocity(new Vector(random.nextDouble(-.16,.16),.23,random.nextDouble(-.16,.16)));
        return mob;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void death(PlayerDeathEvent e) {
        var player = e.getEntity();
        Entity killer = e.getDamageSource().getCausingEntity();
        if (killer == null || !player.getUniqueId().toString().equals(killer.getPersistentDataContainer().get(owner, PersistentDataType.STRING))) return;
        plugin.profileManager().resinAwards(player, killer instanceof Rabbit rabbit && rabbit.getRabbitType() == Rabbit.Type.THE_KILLER_BUNNY
                ? Set.of("surprise", "python") : Set.of("surprise"));
    }
}
