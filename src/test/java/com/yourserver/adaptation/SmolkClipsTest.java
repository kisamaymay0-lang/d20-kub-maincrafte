package com.yourserver.adaptation;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Смолк: каждый клип из yml обязан существовать в модели, иначе он молча не играет. */
class SmolkClipsTest {
    private static final Path MODEL = Path.of("Smolk/smolk.bbmodel");
    private static final Pattern ANIMATE = Pattern.compile("animate\\{a=([a-z_]+)");

    /** JSON — это YAML, поэтому bbmodel читается тем же SnakeYAML. */
    private static Set<String> clips() throws Exception {
        var model = YamlConfiguration.loadConfiguration(MODEL.toFile());
        Set<String> names = new LinkedHashSet<>();
        for (var animation : model.getMapList("animations")) names.add(String.valueOf(animation.get("name")));
        return names;
    }

    private static List<String> lines(Path entity, Path skills) {
        List<String> lines = new ArrayList<>(
                YamlConfiguration.loadConfiguration(entity.toFile()).getStringList("smolk.skills"));
        var metas = YamlConfiguration.loadConfiguration(skills.toFile());
        for (String key : metas.getKeys(false)) lines.addAll(metas.getStringList(key + ".Skills"));
        return lines;
    }

    @Test void everyNamedClipExistsAndIsPlayed() throws Exception {
        Set<String> model = clips();
        assertTrue(model.size() >= 17, "в модели семнадцать клипов: " + model);
        for (var pack : List.of(
                new Path[]{Path.of("Smolk/testpack/entities/smolk.yml"), Path.of("Smolk/testpack/skills/smolk.yml")},
                new Path[]{Path.of("Smolk/content/smolk/entities/smolk.yml"), Path.of("Smolk/content/smolk/skills/smolk.yml")})) {
            var entity = YamlConfiguration.loadConfiguration(pack[0].toFile());
            var states = entity.getConfigurationSection("smolk.animations");
            assertNotNull(states, pack[0].toString());
            Set<String> used = new LinkedHashSet<>();
            for (String state : states.getKeys(false)) {
                assertTrue(model.contains(states.getString(state)), state + " -> " + states.getString(state));
                used.add(states.getString(state));
            }
            for (String line : lines(pack[0], pack[1])) {
                Matcher matcher = ANIMATE.matcher(line);
                if (!matcher.find()) continue;
                assertTrue(model.contains(matcher.group(1)), line);
                used.add(matcher.group(1));
            }
            // jump двигает сервер (leap), остальные клипы обязаны быть задействованы.
            for (String clip : List.of("emerge", "sniff", "eat", "roar", "lie_down", "sleep",
                    "wake_up", "dig", "look_around", "jump")) {
                assertTrue(used.contains(clip), clip + " не задействован в " + pack[0]);
            }
        }
    }
}
