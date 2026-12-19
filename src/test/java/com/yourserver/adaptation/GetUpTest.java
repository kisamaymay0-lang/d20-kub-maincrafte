package com.yourserver.adaptation;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GetUpTest {
    @Test void randomSeries() {
        var orders = new HashSet<List<GetUp.Game>>();
        for (int seed = 0; seed < 100; seed++) {
            var round = new GetUp(DrunkStage.BLACKOUT, new Random(seed));
            assertEquals(5, new HashSet<>(round.games).size());
            orders.add(round.games);
            for (int t = 0; t < 300; t++) assertFalse(round.tick(GetUp.SHIFT));
        }
        assertTrue(orders.size() > 50);
        assertEquals(5, new GetUp(DrunkStage.RUINED, new Random()).games.size());
    }
    @Test void rhythmRequiresFreshStartAndEightBeats() {
        GetUp round = rhythm();
        for (int i = 0; i < 700; i++) {
            round.tick(GetUp.SHIFT);
            assertNull(round.tone);
        }
        round.tick(0);
        round.tick(GetUp.SHIFT);
        assertEquals(GetUp.Tone.START, round.tone);
        round.tick(0);
        for (int t = 0; t <= 110; t++) {
            assertEquals(t == 110, round.tick(t >= 40 && t % 10 == 0 ? GetUp.SHIFT : 0));
        }
    }

    @Test void retriesDoNotExtendDeadline() {
        var round = rhythm();
        round.tick(0);
        round.tick(GetUp.SHIFT);
        for (int t = 0; t < 600; t++) round.tick(0);
        assertEquals(GetUp.Tone.MISS, round.tone);
        round.tick(GetUp.SHIFT);
        assertEquals(GetUp.Tone.START, round.tone);
    }

    private GetUp rhythm() {
        for (int seed = 0; seed < 100; seed++) {
            var round = new GetUp(DrunkStage.WASTED, new Random(seed));
            if (round.games.getFirst() == GetUp.Game.RHYTHM) return round;
        }
        throw new AssertionError();
    }
}
