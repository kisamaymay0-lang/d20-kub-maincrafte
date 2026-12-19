package com.yourserver.adaptation;

import java.nio.file.Path;
import java.util.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ResinTest {
    @Test void medals() throws Exception {
        var config = MedalSettings.load(Path.of("src/main/resources/settings/medals.yml"));
        for (String id : List.of("capsule","junk","doors","surprise","python","invasive","luck","eight")) {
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
                var roll = loot.roll(random, level, i % 3 == 0 ? -20 : 30);
                pools.add(roll.pool());
                assertTrue(roll.count() >= 1 && roll.count() <= (roll.creature() == null ? 8 : level + 1));
                assertTrue(roll.items().size() <= 3);
                assertEquals(roll.items().isEmpty(), roll.creature() != null);
            }
        }
        assertEquals(7, pools.size());
    }
}
