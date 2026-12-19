package com.yourserver.adaptation;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Player;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Приступ тошноты: фантомные блоки и исчезающие лужи.
 *
 * <h2>Два слоя</h2>
 *
 * <ul>
 *   <li><b>Фантомные блоки</b> — сущности {@link BlockDisplay}: выглядят как настоящий
 *       блок, но не имеют коллизии, не ставятся в мир и не дропаются. Вылетают из
 *       <b>лицевой части головы</b> (чуть впереди глаз и чуть ниже), летят по инерции
 *       туда, куда игрок смотрит, и по дуге падают вниз. Долетев до земли, шлёпаются,
 *       брызгают частицами и растворяются. Их видит любой рядом — в этом и зрелище.</li>
 *   <li><b>Лужи</b> — тонкие BlockDisplay на поверхности пола с Interaction для уборки.
 *       Ничего не ставим в мир и не меняем при очистке.</li>
 * </ul>
 *
 * <p>Всё считается по лимитам: одновременно не больше {@code phantom-max} фантомов и
 * {@code puddles-max} луж, поэтому даже вечеринка на двадцать человек не просадит TPS.
 */
final class Vomit {

    /** Сколько «шагов» живёт фантом: один шаг — два тика. */
    private static final int FLIGHT_STEPS = 60;
    /** Гравитация за шаг: сначала блок летит вперёд, потом всё быстрее падает. */
    private static final double GRAVITY = 0.022;
    /** Предел падения, чтобы не телепортироваться сквозь пол. */
    private static final double TERMINAL = 0.30;

    /** Один фантомный блок: летит, крутится, шлёпается и растворяется. */
    private static final class Phantom {
        final BlockDisplay display;
        final BlockData data;
        final float size;
        Vector velocity;
        int life;
        boolean landed;
        double spin;
        float shrink = 1.0f;

        Phantom(BlockDisplay display, BlockData data, float size, Vector velocity) {
            this.display = display;
            this.data = data;
            this.size = size;
            this.velocity = velocity;
            this.life = FLIGHT_STEPS;
        }
    }

    /** Одна лужа: позиция, визуальная часть, область клика и срок жизни. */
    private record Puddle(World world, int x, int y, int z, org.bukkit.entity.Display display, org.bukkit.entity.Interaction hit, long expireTick) {
    }

    /** Блоки, которые бросаем: песок душ, керамика, ил и прочая пакость. */
    private static final Material[] PHANTOM_BLOCKS = {
            Material.SOUL_SAND,
            Material.SAND,
            Material.MUD,
            Material.BROWN_TERRACOTTA,
            Material.GREEN_TERRACOTTA,
            Material.ROOTED_DIRT,
            Material.MOSS_BLOCK,
            Material.SLIME_BLOCK
    };

    private final List<Phantom> phantoms = new ArrayList<>();
    private final List<Puddle> puddles = new ArrayList<>();
    private final Map<String, Integer> puddlesByChunk = new HashMap<>();
    private final Random random = new Random();
    private long tick;

    /** Сколько фантомных блоков сейчас живо. */
    int phantoms() {
        return phantoms.size();
    }

    /** Сколько луж сейчас стоит в мире. */
    int puddles() {
        return puddles.size();
    }

    /**
     * Приступ: облако фантомных блоков изо рта и несколько луж вокруг игрока.
     *
     * @param stage стадия определяет размер выброса
     */
    void burst(Player player, DrunkSettings settings, DrunkStage stage) {
        boolean strong = stage.atLeast(DrunkStage.WASTED);
        if (player == null || settings == null) return;
        if (caught(player)) return;
        World world = player.getWorld();
        Location eyes = player.getEyeLocation();
        Vector forward = eyes.getDirection().normalize();
        // Рот: чуть впереди глаз и чуть ниже — там, где лицо, а не над головой.
        Location mouth = eyes.clone()
                .add(forward.clone().multiply(0.32))
                .add(0, -0.10, 0);

        if (settings.phantomBlocks()) {
            int count = stage.atLeast(DrunkStage.LOST) ? 16 : strong ? 10 : 6;
            for (int i = 0; i < count && phantoms.size() < settings.phantomMax(); i++) {
                spawnPhantom(world, mouth, forward);
            }
        }

        if (settings.puddles()) {
            int puddleCount = switch (stage) {
                case RUINED, BLACKOUT -> 16;
                case COLLAPSING -> 12;
                case LOST -> 9;
                case REELING -> 6;
                default -> strong ? 4 : 2;
            };
            for (int i = 0; i < puddleCount; i++) placePuddle(player, settings, i == 0 && strong, i >= 4);
        }

        world.playSound(eyes, Sound.ENTITY_PLAYER_BURP, SoundCategory.PLAYERS, 0.9F, 0.7F);
        world.playSound(eyes, Sound.BLOCK_MUD_BREAK, SoundCategory.PLAYERS, 0.7F, 0.9F);
        world.spawnParticle(Particle.ITEM_SLIME, mouth, strong ? 18 : 10, 0.16, 0.12, 0.16, 0.02);
        world.spawnParticle(Particle.CRIT, mouth, 8, 0.12, 0.12, 0.12, 0.05);
    }

    /**
     * Один фантом: родился во рту, полетел по инерции взгляда и дальше падает сам.
     * Размер — меньше куба, поэтому он и правда вылетает изо рта, а не из угла блока.
     */
    private void spawnPhantom(World world, Location mouth, Vector forward) {
        Material material = PHANTOM_BLOCKS[random.nextInt(PHANTOM_BLOCKS.length)];
        BlockData data = material.createBlockData();
        float size = 0.40f + random.nextFloat() * 0.18f;
        Location spawn = mouth.clone().add(
                (random.nextDouble() - 0.5) * 0.10,
                (random.nextDouble() - 0.5) * 0.08,
                (random.nextDouble() - 0.5) * 0.10);
        try {
            BlockDisplay display = world.spawn(spawn, BlockDisplay.class, entity -> {
                entity.setBlock(data);
                entity.setTransformation(transform(size, 0));
                entity.setPersistent(false);
                entity.setSilent(true);
                entity.setInvulnerable(true);
            });
            // Небольшая инерция туда, куда смотрит игрок, плюс чуть-чуть разброса.
            Vector velocity = forward.clone().multiply(0.070 + random.nextDouble() * 0.035)
                    .add(new Vector((random.nextDouble() - 0.5) * 0.030,
                            0.004 + random.nextDouble() * 0.012,
                            (random.nextDouble() - 0.5) * 0.030));
            phantoms.add(new Phantom(display, data, size, velocity));
        } catch (RuntimeException ignored) {
            // Сущность не создалась (чужой мир, лимит) — обойдёмся частицами.
        }
    }

    // Trace the actual surface (stairs, slabs, carpets) without replacing player builds.
    private void placePuddle(Player player, DrunkSettings settings, boolean atFeet, boolean scatter) {
        place(player, settings, atFeet, scatter, null);
    }

    private final java.util.Map<org.bukkit.entity.ItemDisplay, Location> landings = new java.util.HashMap<>();

    // Use the first block under the crosshair; never change its contents.
    private boolean caught(Player player) {
        Block block = player.getTargetBlockExact(3, org.bukkit.FluidCollisionMode.NEVER);
        if (block == null || (block.getType() != Material.CAULDRON
                && block.getType() != Material.WATER_CAULDRON)) return false;
        Location at = block.getLocation().add(.5, .95, .5);
        block.getWorld().spawnParticle(Particle.SPLASH, at, 24, .16, .08, .16, .06);
        block.getWorld().playSound(at, org.bukkit.Sound.ENTITY_GENERIC_SPLASH, .65f, .8f);
        return true;
    }

    void food(Player player, DrunkSettings settings, org.bukkit.inventory.ItemStack item) {
        player.getWorld().playSound(player.getLocation(), org.bukkit.Sound.ENTITY_PLAYER_BURP, .9f, .65f);
        if (!caught(player)) place(player, settings, false, false, item);
    }

    private void place(Player player, DrunkSettings settings, boolean atFeet, boolean scatter, org.bukkit.inventory.ItemStack item) {
        if (puddles.size() >= settings.puddleMax()) return;
        World world = player.getWorld();
        Location feet = player.getLocation();
        double yaw = Math.toRadians(feet.getYaw());
        for (int attempt = 0; attempt < 6; attempt++) {
            double distance = atFeet ? 0 : .45 + random.nextDouble() * 1.6;
            if (scatter) yaw = random.nextDouble() * Math.PI * 2;
            Location from = feet.clone().add(-Math.sin(yaw) * distance + random.nextDouble() - .5,
                    1.1, Math.cos(yaw) * distance + random.nextDouble() - .5);
            if (!world.isChunkLoaded(from.getBlockX() >> 4, from.getBlockZ() >> 4)) continue;
            var ray = world.rayTraceBlocks(from, new Vector(0, -1, 0), 3, org.bukkit.FluidCollisionMode.NEVER, false);
            if (ray == null || ray.getHitBlockFace() != BlockFace.UP) continue;
            Location pos = ray.getHitPosition().toLocation(world).add(0, .008, 0);
            if (pos.getBlock().isLiquid() || puddles.stream().anyMatch(existing -> existing.world() == world
                    && existing.display().getLocation().distanceSquared(pos) < .18)) continue;
            Material mat = settings.puddleMaterials().get(random.nextInt(settings.puddleMaterials().size()));
            if (!mat.isBlock() || mat.isAir()) continue;
            float width = .38f + random.nextFloat() * .27f;
            org.bukkit.entity.Display display;
            if (item != null) {
                var food = world.spawn(player.getEyeLocation(), org.bukkit.entity.ItemDisplay.class, entity -> {
                    entity.setPersistent(false);
                    entity.setItemStack(item);
                    entity.setTeleportDuration(8);
                    entity.setRotation(0, 0);
                    entity.setTransformation(new Transformation(new Vector3f(0,.06f,0),
                            new Quaternionf().rotateX(1.57f), new Vector3f(.45f), new Quaternionf()));
                });
                landings.put(food, pos);
                display = food;
                world.spawnParticle(Particle.ITEM, player.getEyeLocation(), 12, .13,.1,.13,.06,item);
            } else display = world.spawn(pos, BlockDisplay.class, entity -> {
                entity.setPersistent(false);
                entity.setBlock(mat.createBlockData());
                entity.setTransformation(new Transformation(new Vector3f(-width/2, 0, -width/2),
                        new Quaternionf(), new Vector3f(width, .07f, width), new Quaternionf()));
            });
            var hit = world.spawn(pos, org.bukkit.entity.Interaction.class, entity -> {
                entity.setPersistent(false);
                entity.setInteractionWidth(width);
                entity.setInteractionHeight(.14f);
                entity.setResponsive(true);
            });
            puddles.add(new Puddle(world, pos.getBlockX(), pos.getBlockY(), pos.getBlockZ(), display, hit,
                    tick + settings.puddleSeconds() * 20L));
            puddlesByChunk.merge(chunkKey(world, pos.getBlockX(), pos.getBlockZ()), 1, Integer::sum);
            world.spawnParticle(Particle.SPLASH, pos, 6, .2, .1, .2, .02);
            return;
        }
    }

    boolean clean(org.bukkit.entity.Entity target) {
        if (!(target instanceof org.bukkit.entity.Interaction)) return false;
        for (Iterator<Puddle> it = puddles.iterator(); it.hasNext();) {
            Puddle puddle = it.next();
            if (puddle.hit() != target) continue;
            it.remove();
            restore(puddle);
            return true;
        }
        return false;
    }

    /**
     * Движение фантомов и уборка луж. Вызывается плагином каждые два тика,
     * поэтому «полёт» выглядит плавно, а работа стоит копейки.
     */
    void tick() {
        tick += 2;
        landings.forEach((food, pos) -> {
            if (food.isValid()) food.teleport(pos);
        });
        landings.clear();

        Iterator<Phantom> iterator = phantoms.iterator();
        while (iterator.hasNext()) {
            Phantom phantom = iterator.next();
            if (phantom.display == null || !phantom.display.isValid()) {
                iterator.remove();
                continue;
            }
            if (--phantom.life <= 0) {
                finish(phantom);
                iterator.remove();
                continue;
            }
            if (phantom.landed) {
                // Шлёпнулся: медленно растворяется, оставляя капли.
                phantom.shrink = Math.max(0f, phantom.shrink - 0.045f);
                applyTransform(phantom);
                if (phantom.life % 6 == 0) splatter(phantom);
                continue;
            }
            fly(phantom);
        }

        if (tick % 20 == 0) {
            Iterator<Puddle> puddlesIterator = puddles.iterator();
            while (puddlesIterator.hasNext()) {
                Puddle puddle = puddlesIterator.next();
                Location pos = puddle.display().getLocation();
                if (puddle.expireTick() > tick && puddle.display().isValid() && puddle.hit().isValid()
                        && !pos.getBlock().isLiquid() && !pos.clone().subtract(0, .03, 0).getBlock().getType().isAir()) continue;
                restore(puddle);
                puddlesIterator.remove();
            }
        }
    }

    /** Шаг полёта: инерция вперёд, гравитация, вращение. На земле — шлёпок. */
    private void fly(Phantom phantom) {
        phantom.velocity = phantom.velocity
                .multiply(new Vector(0.985, 1.0, 0.985))
                .subtract(new Vector(0, GRAVITY, 0));
        if (phantom.velocity.getY() < -TERMINAL) phantom.velocity.setY(-TERMINAL);

        Location next = phantom.display.getLocation().add(phantom.velocity);
        Block block = next.getBlock();
        if (!block.isPassable()) {
            land(phantom, block);
            return;
        }

        phantom.spin += 0.16 + random.nextDouble() * 0.10;
        phantom.display.teleport(next);
        applyTransform(phantom);
        if (phantom.life % 4 == 0) trail(next, phantom.data);
    }

    /** Блок долетел до препятствия: кладём его на поверхность и брызгаем. */
    private void land(Phantom phantom, Block block) {
        phantom.landed = true;
        phantom.life = 18 + random.nextInt(12);
        phantom.shrink = 1.0f;
        Location rest = new Location(block.getWorld(),
                block.getX() + 0.5,
                block.getY() + 1.0 + phantom.size / 2.0,
                block.getZ() + 0.5);
        phantom.display.teleport(rest);
        phantom.velocity = new Vector(0, 0, 0);
        applyTransform(phantom);
        splatter(phantom);
        block.getWorld().playSound(rest, Sound.BLOCK_MUD_BREAK, SoundCategory.PLAYERS, 0.35F, 1.4F);
    }

    /** Брызги от шлёпнувшегося блока. */
    private void splatter(Phantom phantom) {
        splat(phantom.display.getLocation(), phantom.data, 6);
    }

    /** След в воздухе: капли слизи и крошки того самого блока. */
    private void trail(Location at, BlockData data) {
        World world = at.getWorld();
        if (world == null) return;
        try {
            world.spawnParticle(Particle.ITEM_SLIME, at, 2, 0.07, 0.07, 0.07, 0.01);
        } catch (RuntimeException ignored) {
            // Частицы — украшение: если сервер их не знает, плевок всё равно летит.
        }
        try {
            world.spawnParticle(Particle.BLOCK_CRUMBLE, at, 2, 0.08, 0.08, 0.08, data);
        } catch (RuntimeException ignored) {
            // То же самое: без крошек полёт не ломается.
        }
    }

    /** Шлёпок: крошки блока и капли. */
    private void splat(Location at, BlockData data, int count) {
        World world = at.getWorld();
        if (world == null) return;
        try {
            world.spawnParticle(Particle.BLOCK_CRUMBLE, at, count, 0.20, 0.10, 0.20, data);
        } catch (RuntimeException ignored) {
            // Без крошек шлёпок переживём.
        }
        try {
            world.spawnParticle(Particle.SPLASH, at, Math.max(2, count / 2), 0.15, 0.05, 0.15, 0.02);
        } catch (RuntimeException ignored) {
            // И без капель.
        }
    }

    /** Превращение блока: размер и проворот. Центр куба — в точке сущности. */
    private static void applyTransform(Phantom phantom) {
        float size = Math.max(0.02f, phantom.size * phantom.shrink);
        phantom.display.setTransformation(transform(size, phantom.spin));
    }

    private static Transformation transform(float size, double spin) {
        Quaternionf rotation = new Quaternionf()
                .rotationX((float) (spin * 0.7))
                .rotateY((float) spin)
                .rotateZ((float) (spin * 0.4));
        return new Transformation(
                new Vector3f(-size / 2f, -size / 2f, -size / 2f),
                rotation,
                new Vector3f(size, size, size),
                new Quaternionf());
    }

    /** Лужа исчезла: убрать обе сущности и брызнуть напоследок. */
    private void restore(Puddle puddle) {
        World world = puddle.world();
        String key = chunkKey(world, puddle.x(), puddle.z());
        puddlesByChunk.computeIfPresent(key, (chunk, count) -> count <= 1 ? null : count - 1);

        Location pos = puddle.display().getLocation();
        puddle.display().remove();
        puddle.hit().remove();
        if (world.isChunkLoaded(puddle.x() >> 4, puddle.z() >> 4)) {
            world.spawnParticle(Particle.SPLASH, pos, 5, .2, .05, .2, .01);
        }
    }

    private void finish(Phantom phantom) {
        if (phantom.display == null) return;
        Location place = phantom.display.getLocation();
        if (phantom.display.isValid()) phantom.display.remove();
        World world = place.getWorld();
        if (world != null) {
            world.spawnParticle(Particle.ITEM_SLIME, place, 3, 0.1, 0.1, 0.1, 0.01);
        }
    }

    /** Убрать лужи в выгружаемом чанке, чтобы блоки не остались «в воздухе» навсегда. */
    void restoreChunk(World world, int chunkX, int chunkZ) {
        String key = chunkKey(world, chunkX << 4, chunkZ << 4);
        if (!puddlesByChunk.containsKey(key)) return;
        Iterator<Puddle> iterator = puddles.iterator();
        while (iterator.hasNext()) {
            Puddle puddle = iterator.next();
            if (puddle.world() != world || (puddle.x() >> 4) != chunkX || (puddle.z() >> 4) != chunkZ) continue;
            restore(puddle);
            iterator.remove();
        }
        puddlesByChunk.remove(key);
    }

    /** Убрать всё: плагин выключается или перечитывает настройки. */
    void restoreAll() {
        landings.clear();
        for (Phantom phantom : phantoms) finish(phantom);
        phantoms.clear();
        for (Puddle puddle : puddles) restore(puddle);
        puddles.clear();
        puddlesByChunk.clear();
    }

    private static String chunkKey(World world, int blockX, int blockZ) {
        return world.getName() + ":" + (blockX >> 4) + ":" + (blockZ >> 4);
    }
}
