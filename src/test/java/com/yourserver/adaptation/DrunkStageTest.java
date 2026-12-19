package com.yourserver.adaptation;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Таблица стадий опьянения из {@code docs/OPJANENIE.md}: пороги, пересчёт под другой
 * размер шкалы и подписи. Никакого сервера — только числа.
 */
final class DrunkStageTest {

    @Test
    void порогиСтадийНаЭталоннойШкале() {
        assertEquals(DrunkStage.SOBER, DrunkStage.of(0));
        assertEquals(DrunkStage.TIPSY, DrunkStage.of(1), "первая единица — уже навеселе");
        assertEquals(DrunkStage.TIPSY, DrunkStage.of(7));
        assertEquals(DrunkStage.TALKATIVE, DrunkStage.of(8));
        assertEquals(DrunkStage.TALKATIVE, DrunkStage.of(16));
        assertEquals(DrunkStage.SWAYING, DrunkStage.of(17));
        assertEquals(DrunkStage.SWAYING, DrunkStage.of(26));
        assertEquals(DrunkStage.QUEASY, DrunkStage.of(27));
        assertEquals(DrunkStage.QUEASY, DrunkStage.of(36));
        assertEquals(DrunkStage.WASTED, DrunkStage.of(37));
        assertEquals(DrunkStage.WASTED, DrunkStage.of(45));
        assertEquals(DrunkStage.EDGE, DrunkStage.of(46));
        assertEquals(DrunkStage.EDGE, DrunkStage.of(49));
        assertEquals(DrunkStage.REELING, DrunkStage.of(50));
        assertEquals(DrunkStage.LOST, DrunkStage.of(62));
        assertEquals(DrunkStage.COLLAPSING, DrunkStage.of(74));
        assertEquals(DrunkStage.RUINED, DrunkStage.of(87));
        assertEquals(DrunkStage.BLACKOUT, DrunkStage.of(88));
        assertEquals(DrunkStage.BLACKOUT, DrunkStage.of(999), "выше шкалы — всё равно отключка");
        assertEquals(DrunkStage.SOBER, DrunkStage.of(-5), "минус — это трезв");
    }

    @Test
    void блеватьТянетВсёЧащеСКаждойСтадией() {
        int previous = Integer.MAX_VALUE;
        double speed = 0;
        for (DrunkStage stage : DrunkStage.values()) {
            assertTrue(stage.staggerSpeed() >= speed);
            speed = stage.staggerSpeed();
            if (!stage.atLeast(DrunkStage.QUEASY)) continue;
            assertTrue(stage.nauseaInterval() > 0 && stage.nauseaInterval() < previous);
            previous = stage.nauseaInterval();
        }
        assertTrue(DrunkStage.RUINED.stumbleChance() > DrunkStage.LOST.stumbleChance());
    }

    @Test
    void другаяШкалаПересчитываетПороги() {
        // 30 из 60 — это те же 44 из 88, то есть «В стельку».
        assertEquals(DrunkStage.WASTED, DrunkStage.of(30, 60));
        assertEquals(DrunkStage.WASTED, DrunkStage.of(15, 30));
        assertEquals(DrunkStage.BLACKOUT, DrunkStage.of(60, 60));
        assertEquals(DrunkStage.SOBER, DrunkStage.of(0, 60));
        // 8 из 100 — это 7 из 88: ещё «навеселе».
        assertEquals(DrunkStage.TIPSY, DrunkStage.of(8, 100));
        // Нулевая шкала не должна ронять расчёт.
        assertEquals(DrunkStage.BLACKOUT, DrunkStage.of(88, 0));
    }

    @Test
    void стадииСравниваютсяПоСиле() {
        assertTrue(DrunkStage.WASTED.atLeast(DrunkStage.QUEASY));
        assertTrue(DrunkStage.BLACKOUT.atLeast(DrunkStage.SOBER));
        assertFalse(DrunkStage.SOBER.atLeast(DrunkStage.TIPSY));
        assertFalse(DrunkStage.SWAYING.atLeast(DrunkStage.WASTED));
    }

    @Test
    void подписиИИдентификаторы() {
        assertEquals("Трезв", DrunkStage.SOBER.title());
        assertEquals("Навеселе", DrunkStage.TIPSY.title());
        assertEquals("Разговорило", DrunkStage.TALKATIVE.title());
        assertEquals("Шатает", DrunkStage.SWAYING.title());
        assertEquals("Укачало", DrunkStage.QUEASY.title());
        assertEquals("В стельку", DrunkStage.WASTED.title());
        assertEquals("Край", DrunkStage.EDGE.title());
        assertEquals("Отключка", DrunkStage.BLACKOUT.title());

        assertEquals("wasted", DrunkStage.WASTED.id());
        assertEquals(45, DrunkStage.WASTED.to());
        assertEquals(37, DrunkStage.WASTED.from());
        assertEquals(88, DrunkStage.MAX_POINTS);
    }
}
