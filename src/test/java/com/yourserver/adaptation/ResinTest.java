package com.yourserver.adaptation;

import java.nio.file.Path;
import java.util.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ResinTest {
    @Test void axesAndFragmentation() {
        for (String suffix : List.of("", "_hidden", "_with_loot")) {
            String name = "dried_resin_block" + suffix;
            for (String axis : List.of("", "_x", "_z")) assertEquals(name, Resin.variant("f8resurs:" + name + axis));
        }
        assertNull(Resin.variant("minecraft:resin_block"));
        assertEquals(org.bukkit.Material.BONE, ResinLoot.damaged(org.bukkit.Material.BONE_BLOCK));
        assertEquals(org.bukkit.Material.BONE_MEAL, ResinLoot.damaged(org.bukkit.Material.BONE));
    }

    @Test void everyLookHasModel() throws Exception {
        var config = YamlConfiguration.loadConfiguration(
                Path.of("docs/resin/engine/configuration/blocks/resin.yml").toFile());
        var blocks = config.getConfigurationSection("blocks");
        assertNotNull(blocks);
        assertEquals(9 * Resin.LOOKS, blocks.getKeys(false).size());
        var assets = Path.of("docs/resin/pack/assets/f8resurs/models/");
        for (String id : blocks.getKeys(false)) {
            String path = blocks.getString(id + ".state.model.path");
            assertNotNull(path, id);
            assertEquals("solid", blocks.getString(id + ".state.auto_state"), id);
            assertTrue(java.nio.file.Files.exists(
                    assets.resolve(path.substring("f8resurs:".length()) + ".json")), path);
        }
    }

    @Test void looksAndAxes() {
        for (String stage : List.of("", "_hidden", "_with_loot")) {
            for (String axis : List.of("", "_x", "_z")) {
                for (int look = 0; look < Resin.LOOKS; look++) {
                    String id = "f8resurs:dried_resin_block" + stage + axis + (look == 0 ? "" : "_l" + look);
                    assertEquals("dried_resin_block" + stage, Resin.variant(id), id);
                }
            }
        }
        assertEquals(8, Resin.LOOKS);
    }

    @Test void chickenJockeyChance() throws Exception {
        var config = new YamlConfiguration();
        config.load("src/main/resources/settings/resin-loot.yml");
        int total = 0, jockey = 0;
        for (String row : config.getStringList("resin.pools.mobs.entries")) {
            String[] parts = row.trim().split("\\s+");
            int weight = Integer.parseInt(parts[1]);
            total += weight;
            if (parts[0].equals("JOCKEY")) jockey = weight;
        }
        assertEquals(200, total);
        assertEquals(8, jockey * 100 / total);
        assertEquals(28, config.getInt("resin.pools.mobs.weight"));
    }

    @Test void medals() throws Exception {
        var config = MedalSettings.load(Path.of("src/main/resources/settings/medals.yml"));
        for (String id : List.of("capsule","junk","doors","surprise","python","invasive","luck","eight","barbarian")) {
            var medal = config.resin(id);
            assertEquals(medal.metal().ordinal() + 1, medal.reasons().size());
        }
    }

    @Test void bounds() throws Exception {
        var config = new YamlConfiguration();
        config.load("src/main/resources/settings/resin-loot.yml");
        var loot = new ResinLoot(config.getConfigurationSection("resin"));
        var random = new Random(825);
        var pools = new HashSet<String>();
        for (int level = 0; level <= 3; level++) {
            for (int i = 0; i < 5000; i++) {
                var roll = loot.roll(random, level, i % 3 == 0 ? -20 : 30, true);
                pools.add(roll.pool());
                assertTrue(roll.count() >= 1 && roll.count() <= (roll.creature() == null ? 8 : level + 1));
                assertTrue(roll.items().size() <= 3);
                assertEquals(roll.items().isEmpty(), roll.creature() != null);
            }
        }
        assertEquals(7, pools.size());
    }
    @Test void roughMiningAndIndependentBonus() throws Exception {
        var config = new YamlConfiguration();
        config.load("src/main/resources/settings/resin-loot.yml");
        var loot = new ResinLoot(config.getConfigurationSection("resin"));
        var random = new Random(42);
        int skulls = 0, bonuses = 0;
        for (int i = 0; i < 20000; i++) {
            var roll = loot.roll(random, i % 4, 10, false);
            if (roll.creature() == null) assertTrue(roll.count() <= 3 && roll.items().size() <= 2);
            assertFalse(roll.items().containsKey(org.bukkit.Material.SKELETON_SKULL));
            if (roll.crushedSkull()) {
                skulls++;
                assertTrue(roll.items().containsKey(org.bukkit.Material.BONE_MEAL));
            }
            int extra = loot.bonus(random);
            assertTrue(extra >= 0 && extra <= 3);
            if (extra > 0) bonuses++;
        }
        assertTrue(skulls > 0);
        assertTrue(bonuses > 14500 && bonuses < 15500);
    }
}
