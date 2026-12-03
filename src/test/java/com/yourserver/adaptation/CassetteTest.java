package com.yourserver.adaptation;

import org.bukkit.DyeColor;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Кассета: имена моделей из ресурспака, названия по красителям и ингредиенты крафта.
 * Сам предмет (ItemStack) здесь не создаётся — в тестах нет Bukkit-сервера.
 */
class CassetteTest {

    /** Ровно те модели, что заказаны: чистая и по одной на каждый краситель. */
    private static final Set<String> MODELS = Set.of(
            "kasseta", "kasseta_black", "kasseta_brown", "kasseta_gray", "kasseta_light_gray",
            "kasseta_orange", "kasseta_red", "kasseta_blue", "kasseta_green", "kasseta_light_blue",
            "kasseta_lilac", "kasseta_lime", "kasseta_pink", "kasseta_purple", "kasseta_turquoise",
            "kasseta_white", "kasseta_yellow");

    @Test
    void моделиКаждогоКрасителяСовпадаютСРесурспаком() {
        Set<String> all = new HashSet<>();
        all.add(Cassette.model(null));
        for (DyeColor color : DyeColor.values()) all.add(Cassette.model(color));
        assertEquals(MODELS, all);
        assertEquals(17, all.size(), "16 красителей и одна чистая кассета");
    }

    @Test
    void особыеЦветаНазываютсяПоЗаказу() {
        assertEquals("purple", Cassette.slug(DyeColor.MAGENTA), "пурпурный краситель");
        assertEquals("lilac", Cassette.slug(DyeColor.PURPLE), "сиреневый краситель");
        assertEquals("turquoise", Cassette.slug(DyeColor.CYAN), "бирюзовый краситель");
        assertEquals("light_gray", Cassette.slug(DyeColor.LIGHT_GRAY));
    }

    @Test
    void названияБелыеИПоКрасителю() {
        assertEquals("Кассета", Cassette.name(null));
        assertEquals("Зелёная кассета", Cassette.name(DyeColor.GREEN));
        assertEquals("Пурпурная кассета", Cassette.name(DyeColor.MAGENTA));
        assertEquals("Сиреневая кассета", Cassette.name(DyeColor.PURPLE));
        assertEquals("Бирюзовая кассета", Cassette.name(DyeColor.CYAN));
        assertEquals("Светло-серая кассета", Cassette.name(DyeColor.LIGHT_GRAY));
        assertEquals("Чёрная кассета", Cassette.name(DyeColor.BLACK));
        for (DyeColor color : DyeColor.values()) {
            assertTrue(Cassette.name(color).endsWith(" кассета"), Cassette.name(color));
            assertFalse(Cassette.name(color).contains("_"), Cassette.name(color));
        }
    }

    @Test
    void уКаждогоКрасителяЕстьСвойПредметКрасителя() {
        Set<Material> dyes = new HashSet<>();
        for (DyeColor color : DyeColor.values()) {
            Material dye = Cassette.dye(color);
            assertNotNull(dye);
            assertTrue(dye.name().endsWith("_DYE"), dye.name());
            dyes.add(dye);
        }
        assertEquals(16, dyes.size(), "шестнадцать разных красителей");
    }

    @Test
    void песниКрутятсяПоКругу() {
        assertEquals(1, Cassette.nextIndex(0, 5));
        assertEquals(2, Cassette.nextIndex(1, 5));
        assertEquals(0, Cassette.nextIndex(4, 5), "после пятой песни снова первая");
        assertEquals(0, Cassette.nextIndex(3, 0), "пустая кассета");
        assertEquals(1, Cassette.nextIndex(-2, 3), "кривой номер считается нулевым: дальше вторая песня");
    }

    @Test
    void шифтПкмИдётВОбратномПорядке() {
        assertEquals(0, Cassette.previousIndex(1, 5));
        assertEquals(4, Cassette.previousIndex(0, 5), "с первой — на последнюю");
        assertEquals(0, Cassette.previousIndex(3, 0), "пустая кассета");
        for (int i = 0; i < 5; i++) {
            assertEquals(i, Cassette.previousIndex(Cassette.nextIndex(i, 5), 5),
                    "вперёд и назад возвращают на ту же строку");
        }
    }

    @Test
    void отметкаЗвучащейПесниБезСелектораВарианта() {
        assertEquals("\u25B6 ", Cassette.MARKER);
        assertFalse(Cassette.MARKER.contains(Cassette.VARIATION_SELECTOR),
                "VS16 клиент рисует квадратиком после стрелки");
    }

    @Test
    void порядокСтрокВОписанииНеМеняется() {
        List<String> tracks = List.of("MUSIC_DISC_CAT", "MUSIC_DISC_BLOCKS", "MUSIC_DISC_CHIRP");
        List<String> stored = Cassette.decodeTracks(Cassette.encodeTracks(tracks));
        for (int i = 0; i < tracks.size(); i++) {
            assertEquals(tracks.get(i), stored.get(i), "строка " + (i + 1) + " остаётся на своём месте");
        }
    }

    @Test
    void песниХранятсяСписком() {
        List<String> tracks = List.of("MUSIC_DISC_CAT", "MUSIC_DISC_BLOCKS");
        String encoded = Cassette.encodeTracks(tracks);
        assertEquals("MUSIC_DISC_CAT,MUSIC_DISC_BLOCKS", encoded);
        assertEquals(tracks, Cassette.decodeTracks(encoded), "порядок песен сохраняется");
        assertEquals(List.of(), Cassette.decodeTracks(""));
        assertEquals(List.of(), Cassette.decodeTracks(null));
    }

    @Test
    void пропавшиеИЧужиеСтрокиПропускаются() {
        assertEquals(List.of("MUSIC_DISC_CAT", "MUSIC_DISC_BLOCKS"),
                Cassette.decodeTracks("MUSIC_DISC_CAT, ЭТО_НЕ_МАТЕРИАЛ ,MUSIC_DISC_BLOCKS"));
    }

    @Test
    void свояМузыкаЖивётВКассетеТокеном() {
        assertEquals(List.of("#lava", "MUSIC_DISC_CAT"),
                Cassette.decodeTracks("#lava,MUSIC_DISC_CAT"), "своя песня — токен с решёткой");
        assertEquals(List.of(), Cassette.decodeTracks("#"), "пустой токен не песня");
        assertTrue(Cassette.isKnownToken("#lava"));
        assertFalse(Cassette.isKnownToken("ЭТО_НЕ_МАТЕРИАЛ"));
    }

    @Test
    void большеПятиПесенВКассетуНеЛезет() {
        String seven = String.join(",",
                "MUSIC_DISC_CAT", "MUSIC_DISC_BLOCKS", "MUSIC_DISC_CHIRP", "MUSIC_DISC_FAR",
                "MUSIC_DISC_MALL", "MUSIC_DISC_MELLOHI", "MUSIC_DISC_STAL");
        assertEquals(Cassette.MAX_TRACKS, Cassette.decodeTracks(seven).size());
        assertEquals(5, Cassette.MAX_TRACKS);
    }

    @Test
    void записаннаяКассетаДругойМатериал() {
        assertNotEquals(Cassette.MATERIAL, Cassette.RECORDED_MATERIAL,
                "печку нельзя ловить рецептом на бумагу: записанная кассета — свой материал");
        assertEquals(Material.DISC_FRAGMENT_5, Cassette.RECORDED_MATERIAL,
                "у осколка пластинки нет ванильных рецептов — кассету не потратят в крафте");
    }

    @Test
    void слотыНаполненияИдутПоПорядку() {
        assertEquals(List.of(10, 11, 12, 13, 14), Apvsh.FILLING_ORDER,
                "порядок песен на кассете — слева направо по слотам наполнения");
    }

    @Test
    void крафтИзПредметовАНеИзБлоков() {
        assertEquals(List.of(Material.NETHER_BRICK, Material.GOLD_NUGGET, Material.PAPER, Material.DRIED_KELP),
                Cassette.base(), "незерский кирпич и сушёная ламинария — предметы");
        assertFalse(Cassette.base().contains(Material.NETHER_BRICKS), "незерский блок не подходит");
        assertFalse(Cassette.base().contains(Material.DRIED_KELP_BLOCK), "блок ламинарии не подходит");
        assertEquals(Material.PAPER, Cassette.MATERIAL);
    }
}
