package com.yourserver.adaptation;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ProfileIconsTest {
    @Test
    void openProfileLinkIsWhiteAndUnderlined() {
        var link = ProfileIcons.openProfile();
        assertEquals("Открыть профиль", PlainTextComponentSerializer.plainText().serialize(link));
        assertEquals(NamedTextColor.WHITE, link.color());
        assertEquals(TextDecoration.State.TRUE, link.decoration(TextDecoration.UNDERLINED));
    }

    @Test
    void votesContainCountsAndTwoImageGlyphsInsteadOfWords() {
        var row = ProfileIcons.votes(6, 0);
        assertEquals("6 \uE101  |  0 \uE102", PlainTextComponentSerializer.plainText().serialize(row));
        assertEquals(2, row.children().stream().filter(child -> ProfileIcons.FONT.equals(child.font())).count());
        for (ProfileMedal.Metal metal : ProfileMedal.Metal.values()) {
            assertEquals(ProfileIcons.FONT, ProfileIcons.medal(metal).font());
        }
    }

    @Test
    void prefixIconTakesGlyphFromItsFileAndNameStaysWhiteInDefaultFont() {
        var prefix = new PrefixCatalog.Prefix("pref1", "Морозный", TextColor.color(0x8FE3F5), "pref1", 1);
        var icon = ProfileIcons.prefixIcon(prefix);
        assertEquals("\uE106", PlainTextComponentSerializer.plainText().serialize(icon));
        assertEquals(ProfileIcons.FONT, icon.font(), "Иконка рисуется шрифтом профиля");
        // Ник не меняется: префикс добавляет только иконку, имя остаётся белым обычным шрифтом.
        // (Если ник унаследует шрифт иконки, клиент покажет его буквы пустыми квадратами.)
        var row = ProfileIcons.prefixedName(prefix, "Steve");
        // Между иконкой префикса и ником — пробел: (префикс) Ник, а не слипшись.
        assertEquals("\uE106 Steve", PlainTextComponentSerializer.plainText().serialize(row));
        assertEquals(NamedTextColor.WHITE, leafColor(row, "Steve"));
        assertEquals(Key.key("minecraft", "default"), leafFont(row, "Steve"));
        assertEquals(ProfileIcons.FONT, leafFont(row, "\uE106"));
        // Не prefN-файлы иконки не имеют; без префикса ник белый обычным шрифтом.
        var custom = new PrefixCatalog.Prefix("pref11", "Самодельный", TextColor.color(0x123456), "my_icon", 11);
        assertEquals("", PlainTextComponentSerializer.plainText().serialize(ProfileIcons.prefixIcon(custom)));
        var plain = ProfileIcons.prefixedName(null, "Steve");
        assertEquals(NamedTextColor.WHITE, plain.color());
        assertEquals(Key.key("minecraft", "default"), plain.font());
    }

    /** Шрифт листа с заданным текстом (текст может быть частью строки из нескольких листьев). */
    private static Key leafFont(Component component, String leaf) {
        if (leaf.equals(PlainTextComponentSerializer.plainText().serialize(component))) return component.font();
        for (Component child : component.children()) {
            Key found = leafFont(child, leaf);
            if (found != null) return found;
        }
        return null;
    }

    /** Цвет листа с заданным текстом (текст может быть частью префиксной строки из нескольких листьев). */
    private static TextColor leafColor(Component component, String leaf) {
        if (leaf.equals(PlainTextComponentSerializer.plainText().serialize(component))) return component.color();
        for (Component child : component.children()) {
            TextColor found = leafColor(child, leaf);
            if (found != null) return found;
        }
        return null;
    }

    @Test
    void foodCatalogIncludesBothFishCaviarsAndSandwiches() {
        assertTrue(F8Command.ITEM_CATALOG.containsAll(List.of("empty_cod", "empty_salmon", "red_caviar", "black_caviar",
                "caviar_sandwich_red", "caviar_sandwich_black", "water_flask", "poison_flask")));
        assertTrue(F8Command.ITEM_CATALOG.containsAll(List.of("icy_rime", "rime", "depleted_rime", "ice_caviar", "ice_caviar_sandwich")));
        assertTrue(java.util.Collections.disjoint(F8Command.ITEM_CATALOG, List.of(
                "rime_potion", "rime_potion_splash", "rime_potion_lingering")));
        assertTrue(F8Command.ITEM_CATALOG.containsAll(List.of("ancient_jug")));
        assertTrue(F8Command.ITEM_CATALOG.containsAll(List.of("crab_claw")));
        assertTrue(F8Command.ITEM_CATALOG.containsAll(List.of("shaker")));
        assertTrue(F8Command.ITEM_CATALOG.containsAll(List.of("hot_water")));
        assertTrue(F8Command.ITEM_CATALOG.containsAll(List.of("pirate_rum")));
        assertTrue(F8Command.ITEM_CATALOG.containsAll(List.of(
                "cigarette", "cigarette_lit",
                "cigarette_small", "cigarette_small_lit",
                "cigarette_regular", "cigarette_regular_lit")),
                "В каталоге есть холодная и горящая модель каждой сигареты");
        assertTrue(F8Command.ITEM_CATALOG.contains("chisel"));
        assertEquals(25, F8Command.ITEM_CATALOG.stream().distinct().count());
    }

    @Test
    void drinkMenuListsEveryDrink() {
        assertEquals(List.of("drink_mead", "drink_matcha_tea", "drink_daiquiri",
                        "drink_iced_latte", "drink_murk", "drink_pirate_rum"),
                F8Command.DRINK_CATALOG, "в меню напитков ровно все напитки плагина");
        // Идентификаторы меню повторяют id рецептов шейкера — так проще сверять.
        assertTrue(F8Command.DRINK_CATALOG.contains("drink_" + Shaker.RECIPE_MEAD));
        assertTrue(F8Command.DRINK_CATALOG.contains("drink_" + Shaker.RECIPE_MATCHA_TEA));
        assertTrue(F8Command.DRINK_CATALOG.contains("drink_" + Shaker.RECIPE_DAIQUIRI));
        assertTrue(F8Command.DRINK_CATALOG.contains("drink_" + Shaker.RECIPE_ICED_LATTE));
        assertTrue(F8Command.DRINK_CATALOG.contains("drink_" + Shaker.RECIPE_MURK));
        // Напиток, добавленный в settings/recipe-poilo.yml, попадает в меню сам.
        for (String id : F8Command.DRINK_CATALOG) {
            assertTrue(F8Command.drinkCatalog().contains(id), id);
        }
        for (DrinkRecipes.Drink drink : DrinkRecipes.current().list()) {
            assertTrue(F8Command.drinkCatalog().contains("drink_" + drink.id()), drink.id());
        }
    }
}
