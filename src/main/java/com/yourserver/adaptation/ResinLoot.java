package com.yourserver.adaptation;

import java.util.*;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;

/** No world state: one roll on extraction, never on generation or silk harvest. */
final class ResinLoot {
    enum Creature { CAVE_SPIDER, SILVERFISH, ZOMBIE, BAT, RABBIT, SLIME, SPIDER, CHICKEN, FOX, KILLER, JOCKEY }
    record Roll(String pool, Map<Material,Integer> items, Creature creature, int count, boolean crushedSkull) {}
    private record Entry(String name, int weight, int cap) {}
    private record Pool(String id, int weight, List<Entry> entries) {}
    private final List<Pool> pools = new ArrayList<>();
    private final List<List<Integer>> amounts, groups, pickaxe;
    private final int bonusPercent;
    private final List<Integer> kinds;

    ResinLoot(ConfigurationSection config) {
        amounts = rows(config, "amounts", 8);
        bonusPercent = Math.clamp(config.getInt("bonus-percent", 75), 0, 100);
        pickaxe = rows(config, "pickaxe-amounts", 3);
        groups = rows(config, "groups", 4);
        kinds = weights(config.getIntegerList("kinds"), 3);
        var section = Objects.requireNonNull(config.getConfigurationSection("pools"));
        for (String id : section.getKeys(false)) {
            int weight = section.getInt(id + ".weight");
            if (weight == 0) continue;
            var entries = new ArrayList<Entry>();
            for (String row : section.getStringList(id + ".entries")) {
                String[] parts = row.trim().split("\\s+");
                boolean mob = id.equals("mobs");
                if (mob) Creature.valueOf(parts[0]); else Material.valueOf(parts[0]);
                var entry = new Entry(parts[0], Integer.parseInt(parts[1]), mob ? 1 : Integer.parseInt(parts[2]));
                if (entry.weight <= 0 || entry.cap <= 0) throw new IllegalArgumentException(row);
                entries.add(entry);
            }
            if (entries.isEmpty() || weight < 0) throw new IllegalArgumentException(id);
            pools.add(new Pool(id, weight, entries));
        }
        if (pools.isEmpty()) throw new IllegalArgumentException("No resin pools");
    }

    private static List<Integer> weights(List<Integer> row, int size) {
        if (row.size() != size || row.stream().anyMatch(i -> i < 0) || row.stream().noneMatch(i -> i > 0))
            throw new IllegalArgumentException("Invalid weights: " + row);
        return row;
    }

    private static List<List<Integer>> rows(ConfigurationSection config, String key, int size) {
        var result = new ArrayList<List<Integer>>();
        for (Object row : config.getList(key, List.of()))
            result.add(weights(((List<?>) row).stream().map(i -> Integer.parseInt(i.toString())).toList(), size));
        if (result.size() != 4) throw new IllegalArgumentException(key);
        return result;
    }

    private static int pick(Random random, List<Integer> weights) {
        int ticket = random.nextInt(weights.stream().mapToInt(Integer::intValue).sum());
        for (int i = 0; i < weights.size(); i++) if ((ticket -= weights.get(i)) < 0) return i;
        throw new IllegalStateException();
    }

    int bonus(Random random) {
        return random.nextInt(100) < bonusPercent ? 1 + random.nextInt(3) : 0;
    }

    // One conversion only: e.g. a bone block becomes a bone, never bone meal.
    static Material damaged(Material type) {
        return switch (type) {
            case BONE, SKELETON_SKULL -> Material.BONE_MEAL;
            case BONE_BLOCK -> Material.BONE;
            case RAW_GOLD -> Material.GOLD_NUGGET;
            case RAW_IRON -> Material.IRON_NUGGET;
            case RAW_COPPER -> Material.COPPER_NUGGET;
            case ARMADILLO_SCUTE, TURTLE_SCUTE, SMALL_AMETHYST_BUD, MEDIUM_AMETHYST_BUD -> Material.AIR;
            case AMETHYST_BLOCK, LARGE_AMETHYST_BUD, AMETHYST_CLUSTER -> Material.AMETHYST_SHARD;
            case RAW_IRON_BLOCK, IRON_ORE, DEEPSLATE_IRON_ORE -> Material.RAW_IRON;
            case RAW_COPPER_BLOCK, COPPER_ORE, DEEPSLATE_COPPER_ORE -> Material.RAW_COPPER;
            case RAW_GOLD_BLOCK, GOLD_ORE, DEEPSLATE_GOLD_ORE -> Material.RAW_GOLD;
            case DIAMOND_ORE, DEEPSLATE_DIAMOND_ORE -> Material.DIAMOND;
            case EMERALD_ORE, DEEPSLATE_EMERALD_ORE -> Material.EMERALD;
            case LAPIS_ORE, DEEPSLATE_LAPIS_ORE -> Material.LAPIS_LAZULI;
            case REDSTONE_ORE, DEEPSLATE_REDSTONE_ORE -> Material.REDSTONE;
            case COAL_ORE, DEEPSLATE_COAL_ORE -> Material.COAL;
            default -> type;
        };
    }

    Roll roll(Random random, int fortune, int y, boolean careful) {
        int level = Math.clamp(fortune, 0, 3);
        Pool pool = pools.get(pick(random, pools.stream().map(Pool::weight).toList()));
        var available = new ArrayList<>(pool.entries);
        if (pool.id.equals("mobs")) {
            Entry mob = available.get(pick(random, available.stream().map(Entry::weight).toList()));
            return new Roll(pool.id, Map.of(), Creature.valueOf(mob.name), pick(random, groups.get(level)) + 1, false);
        }
        int total = pick(random, (careful ? amounts : pickaxe).get(level)) + 1;
        int maxKinds = careful ? 3 : 2;
        int types = Math.min(Math.min(total, maxKinds), pick(random, kinds) + 1);
        var selected = new LinkedHashMap<Entry,Integer>();
        for (int i = 0; i < total; i++) {
            var room = selected.keySet().stream().filter(e -> selected.get(e) < e.cap).toList();
            if ((selected.size() < types || room.isEmpty()) && !available.isEmpty() && selected.size() < maxKinds) {
                Entry next = available.remove(pick(random, available.stream().map(Entry::weight).toList()));
                selected.put(next, 1);
            } else if (!room.isEmpty()) selected.merge(room.get(random.nextInt(room.size())), 1, Integer::sum);
            else break; // hard caps take precedence over target count
        }
        Map<Material,Integer> drops = new EnumMap<>(Material.class);
        boolean crushed = false;
        int remaining = 3;
        for (var pair : selected.entrySet()) {
            String name = pair.getKey().name;
            if (name.endsWith("_ORE") && !name.equals("COAL_ORE") && !name.equals("EMERALD_ORE")
                    && !name.startsWith("DEEPSLATE_") && (y < 0 || y <= 8 && random.nextBoolean())) name = "DEEPSLATE_" + name;
            Material original = Material.valueOf(name);
            Material result = careful ? original : damaged(original);
            int n = pair.getValue();
            if (!careful) {
                if (original == Material.SKELETON_SKULL) crushed = true;
                if (result == Material.AIR) continue;
                if (original == Material.AMETHYST_CLUSTER) n *= 2;
                if (result == Material.DIAMOND || result == Material.EMERALD) n = 1 - drops.getOrDefault(result, 0);
                n = Math.min(n, remaining);
                remaining -= n;
            }
            if (n > 0) drops.merge(result, n, Integer::sum);
        }
        return new Roll(pool.id, drops, null, drops.values().stream().mapToInt(Integer::intValue).sum(), crushed);
    }
}
