package com.yourserver.adaptation;

import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GetUpTest {
    @Test void requiresFreshPressAndBouncesAtEdges() {
        var round = new GetUp(DrunkStage.BLACKOUT, new Random(1));
        for (int i = 0; i < 80; i++) {
            assertFalse(round.tick(GetUp.SHIFT));
            assertNull(round.tone);
        }
        round.tick(0);
        round.tick(GetUp.SHIFT);
        assertEquals(GetUp.Tone.START, round.tone);
        for (int key : new int[]{GetUp.D, GetUp.A}) {
            for (int i = 0; i < 60; i++) {
                assertFalse(round.tick(key));
                assertNotEquals(GetUp.Tone.START, round.tone);
                round.prompt();
            }
            round.tick(GetUp.SHIFT);
            assertNotEquals(GetUp.Tone.START, round.tone);
        }
    }

    @Test void stageChangesFillButNotMovement() {
        var light = new GetUp(DrunkStage.WASTED, new Random(1));
        var heavy = new GetUp(DrunkStage.BLACKOUT, new Random(1));
        for (int key : new int[]{0, GetUp.SHIFT, 0, 0, 0, 0}) {
            light.tick(key);
            heavy.tick(key);
        }
        assertTrue(light.dots() > heavy.dots());
    }
    @Test void zoneWidthAndSeconds() {
        var narrow = new GetUp(DrunkStage.BLACKOUT, new Random(1), 2, 0);
        var wide = new GetUp(DrunkStage.BLACKOUT, new Random(1), 25, 0);
        for (var round : new GetUp[]{narrow, wide}) {
            round.tick(0);
            round.tick(GetUp.SHIFT);
        }
        for (int i = 0; i < 300; i++) {
            narrow.tick(0);
            wide.tick(0);
        }
        assertTrue(wide.dots() >= narrow.dots(), "широкая зона ловится не реже узкой");

        var quick = new GetUp(DrunkStage.WASTED, new Random(1), 21, 1);
        var slow = new GetUp(DrunkStage.WASTED, new Random(1), 21, 20);
        boolean quickWon = false, slowWon = false;
        quick.tick(0);
        slow.tick(0);
        quick.tick(GetUp.SHIFT);
        slow.tick(GetUp.SHIFT);
        for (int i = 0; i < 21; i++) {
            quickWon |= quick.tick(0);
            slowWon |= slow.tick(0);
        }
        assertTrue(quickWon, "секунда набирается за 21 тик");
        assertFalse(slowWon, "двадцать секунд за 21 тик не набираются");
    }
    @Test void startedOnlyAfterShiftPress() {
        var round = new GetUp(DrunkStage.BLACKOUT, new Random(1), 5, 2);
        assertFalse(round.started(), "до Shift раунд ещё не идёт");
        round.tick(GetUp.SHIFT);
        assertFalse(round.started(), "Shift уже зажат с прошлого раза");
        round.tick(0);
        round.tick(GetUp.SHIFT);
        assertTrue(round.started(), "свежее нажатие начинает попытку");
    }
}
