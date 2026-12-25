package com.yourserver.adaptation;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Общий каталог меню /f8: оба броска, плакаты, напитки, кассеты и косметика — без дублей. */
final class F8CatalogTest {

    @Test
    void общийКаталогБезДублейИСоВсемВажным() {
        List<String> ids = F8Command.allItemIds(List.of("drink_mead"), List.of("cosmetic:kosmetika1"));
        assertEquals(ids.size(), ids.stream().distinct().count(), "в каталоге не должно быть дублей: " + ids);
        // Оба броска, плакаты, кувшин с водой, раскрытая смола.
        for (String id : List.of("d20", "d20_old", "poster_1", "poster_2", "jug_filled", "resin_loot",
                "adaptation_3", "rollback_totem", "cassette", "cassette_white", "drink_mead",
                "cosmetic:kosmetika1", "chisel", "shaker")) {
            assertTrue(ids.contains(id), "нет предмета " + id + " в каталоге " + ids);
        }
    }

    @Test
    void кассетыПустаяИПоЦветам() {
        List<String> ids = F8Command.cassetteCatalogIds();
        assertEquals(17, ids.size(), "пустая кассета + 16 цветов красителя");
        assertTrue(ids.contains("cassette_black"));
    }
}
