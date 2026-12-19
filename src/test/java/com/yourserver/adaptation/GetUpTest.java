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
}
