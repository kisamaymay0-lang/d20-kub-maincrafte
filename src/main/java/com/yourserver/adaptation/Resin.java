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
        for (String id : List.of(BASE, FULL)) {
            var key = new NamespacedKey(plugin, id);
            Bukkit.removeRecipe(key);
            Bukkit.addRecipe(new FurnaceRecipe(key, new ItemStack(Material.RESIN_CLUMP),
                    new RecipeChoice.ExactChoice(item(id)), .1f, 200));
        }
    }

    void reload() {
        try {
            loot = new ResinLoot(plugin.getConfig().getConfigurationSection("resin"));
        } catch (RuntimeException error) {
            plugin.getLogger().log(java.util.logging.Level.WARNING, "Ошибка resin-loot.yml", error);
        }
    }

    private ItemStack item(String id) {
        ItemStack stack = new ItemStack(Material.CALCITE);
        var meta = stack.getItemMeta();
        meta.itemName(Component.text("Блок засохшей смолы").decoration(TextDecoration.ITALIC, false));
        meta.setItemModel(new NamespacedKey("f8resurs", id));
        meta.getPersistentDataContainer().set(itemKey, PersistentDataType.STRING, id);
        stack.setItemMeta(meta);
        return stack;
    }

    void give(Player player, int count) {
        for (String id : List.of(BASE, FULL)) {
            var stack = item(id);
            stack.setAmount(count);
            player.getInventory().addItem(stack).values().forEach(rest -> player.getWorld().dropItem(player.getLocation(), rest));
        }
    }

    private NamespacedKey marker(Block b) {
        return new NamespacedKey(plugin, "resin_" + (b.getX() & 15) + "_" + b.getY() + "_" + (b.getZ() & 15));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void place(BlockPlaceEvent e) {
        var stack = e.getItemInHand();
        if (stack.getType() != Material.CALCITE) return;
        String id = stack.getItemMeta().getPersistentDataContainer().get(itemKey, PersistentDataType.STRING);
        if (!BASE.equals(id) && !FULL.equals(id)) return;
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
            if (FULL.equals(id) && player.getPersistentDataContainer().has(silk))
                data.set(marker(b), PersistentDataType.STRING, player.getUniqueId().toString());
        }
        player.sendBlockChange(b.getLocation(), b.getBlockData());
        b.getWorld().playSound(b.getLocation(), Sound.BLOCK_DEEPSLATE_PLACE, 1f, .8f);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void mine(BlockBreakEvent e) {
        Block b = e.getBlock();
        String id = CraftEngineSupport.idAt(b);
        if (id == null || !id.startsWith("f8resurs:" + BASE)) return;
        String variant = id.substring("f8resurs:".length()).replaceFirst("_[xz]$", "");
        if (!BASE.equals(variant) && !FULL.equals(variant)) return;
        Player player = e.getPlayer();
        ItemStack tool = player.getInventory().getItemInMainHand();
        boolean pick = tool.getType().name().endsWith("_PICKAXE");
        boolean sealed = tool.containsEnchantment(Enchantment.SILK_TOUCH);
        boolean open = FULL.equals(variant) && !sealed;
        if (open && loot == null && pick) { e.setCancelled(true); return; }
        boolean drops = e.isDropItems() && pick && player.getGameMode() != GameMode.CREATIVE;
        e.setDropItems(false);
        if (!CraftEngineSupport.remove(b)) { e.setCancelled(true); return; }
        var chunk = b.getChunk().getPersistentDataContainer();
        boolean imported = b.getWorld().getEnvironment() == World.Environment.NETHER
                && player.getUniqueId().toString().equals(chunk.get(marker(b), PersistentDataType.STRING));
        if (b.getWorld().getEnvironment() == World.Environment.NETHER) chunk.remove(marker(b));
        if (!drops) return;
        Location at = b.getLocation().add(.5, .04, .5);
        if (!open) {
            if (FULL.equals(variant)) player.getPersistentDataContainer().set(silk, PersistentDataType.BYTE, (byte)1);
            b.getWorld().dropItemNaturally(at, item(variant));
            return;
        }
        int luck = tool.getEnchantmentLevel(Enchantment.FORTUNE);
        var roll = loot.roll(random, luck, b.getY());
        Set<String> awards = new HashSet<>();
        awards.add("capsule");
        if (roll.creature() == null) {
            roll.items().forEach((type, n) -> b.getWorld().dropItemNaturally(at, new ItemStack(type, n)));
            if (roll.pool().equals("junk")) awards.add("junk");
            if (roll.count() == 8 && roll.items().size() == 3) awards.add("eight");
        } else {
            int hostiles = 0;
            at.getWorld().spawnParticle(Particle.BLOCK, at.clone().add(0,.4,0), 36,.28,.3,.28,.1,Material.RESIN_BLOCK.createBlockData());
            at.getWorld().playSound(at, Sound.BLOCK_DEEPSLATE_BREAK, 1f, 1.3f);
            for (int i = 0; i < roll.count(); i++) {
                LivingEntity mob = release(at, roll.creature(), player);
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

    private LivingEntity release(Location at, ResinLoot.Creature kind, Player player) {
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
            entity.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 50, 2));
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
