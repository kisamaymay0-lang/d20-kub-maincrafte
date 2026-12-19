package com.yourserver.adaptation;

import java.util.*;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;

/** No world state: one roll on extraction, never on generation or silk harvest. */
final class ResinLoot {
    enum Creature { CAVE_SPIDER, SILVERFISH, ZOMBIE, BAT, RABBIT, SLIME, SPIDER, CHICKEN, FOX, KILLER, JOCKEY }
    record Roll(String pool, Map<Material,Integer> items, Creature creature, int count) {}
    private record Entry(String name, int weight, int cap) {}
    private record Pool(String id, int weight, List<Entry> entries) {}
    private final List<Pool> pools = new ArrayList<>();
    private final List<List<Integer>> amounts, groups;
    private final List<Integer> kinds;

    ResinLoot(ConfigurationSection config) {
        amounts = rows(config, "amounts", 8);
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

    Roll roll(Random random, int fortune, int y) {
        int level = Math.clamp(fortune, 0, 3);
        Pool pool = pools.get(pick(random, pools.stream().map(Pool::weight).toList()));
        var available = new ArrayList<>(pool.entries);
        if (pool.id.equals("mobs")) {
            Entry mob = available.get(pick(random, available.stream().map(Entry::weight).toList()));
            return new Roll(pool.id, Map.of(), Creature.valueOf(mob.name), pick(random, groups.get(level)) + 1);
        }
        int total = pick(random, amounts.get(level)) + 1;
        int types = Math.min(total, pick(random, kinds) + 1);
        var selected = new LinkedHashMap<Entry,Integer>();
        for (int i = 0; i < total; i++) {
            var room = selected.keySet().stream().filter(e -> selected.get(e) < e.cap).toList();
            if ((selected.size() < types || room.isEmpty()) && !available.isEmpty() && selected.size() < 3) {
                Entry next = available.remove(pick(random, available.stream().map(Entry::weight).toList()));
                selected.put(next, 1);
            } else if (!room.isEmpty()) selected.merge(room.get(random.nextInt(room.size())), 1, Integer::sum);
            else break; // hard caps take precedence over target count
        }
        Map<Material,Integer> drops = new EnumMap<>(Material.class);
        for (var pair : selected.entrySet()) {
            String name = pair.getKey().name;
            if (name.endsWith("_ORE") && !name.equals("COAL_ORE") && !name.equals("EMERALD_ORE")
                    && !name.startsWith("DEEPSLATE_") && (y < 0 || y <= 8 && random.nextBoolean())) name = "DEEPSLATE_" + name;
            drops.merge(Material.valueOf(name), pair.getValue(), Integer::sum);
        }
        return new Roll(pool.id, drops, null, drops.values().stream().mapToInt(Integer::intValue).sum());
    }
}
