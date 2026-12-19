package com.yourserver.adaptation;

import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GetUpTest {
    @Test void requiresFreshPressAndRestAfterFall() {
        var round = new GetUp(DrunkStage.WASTED, new Random(1));
        for (int i = 0; i < 80; i++) {
            assertFalse(round.tick(GetUp.SHIFT));
            assertNull(round.tone);
        }
        round.tick(0);
        round.tick(GetUp.SHIFT);
        assertEquals(GetUp.Tone.START, round.tone);
        for (int i = 0; i < 50 && round.tone != GetUp.Tone.MISS; i++) round.tick(GetUp.D);
        assertEquals(GetUp.Tone.MISS, round.tone);
        for (int i = 0; i < 40; i++) {
            round.tick(i % 2 == 0 ? GetUp.SHIFT : 0);
            assertNull(round.tone);
        }
        round.tick(GetUp.SHIFT);
        assertEquals(GetUp.Tone.START, round.tone);
        assertEquals(0, round.dots());
    }

    @Test void stageChangesFillButNotMovement() {
        var light = new GetUp(DrunkStage.WASTED, new Random(1));
        var heavy = new GetUp(DrunkStage.BLACKOUT, new Random(1));
        boolean faster = false;
        for (int keys : new int[]{0, GetUp.SHIFT}) {
            light.tick(keys);
            heavy.tick(keys);
        }
        for (int i = 0; i < 50; i++) {
            int key = i < 10 ? GetUp.A : GetUp.D;
            light.tick(key);
            heavy.tick(key);
            faster |= light.dots() > heavy.dots();
            if (light.tone == GetUp.Tone.MISS) {
                assertEquals(GetUp.Tone.MISS, heavy.tone);
                assertTrue(faster);
                return;
            }
        }
        fail("Expected to cross the edge");
    }
}
