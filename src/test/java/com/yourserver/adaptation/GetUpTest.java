package com.yourserver.adaptation;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GetUpTest {
    @Test void randomSeries() {
        var orders = new HashSet<List<GetUp.Game>>();
        for (int seed = 0; seed < 100; seed++) {
            var round = new GetUp(DrunkStage.BLACKOUT, new Random(seed));
            assertEquals(6, new HashSet<>(round.games).size());
            orders.add(round.games);
            for (int t = 0; t < 300; t++) assertFalse(round.tick(GetUp.SHIFT, 0));
        }
        assertTrue(orders.size() > 50);
        assertEquals(5, new GetUp(DrunkStage.RUINED, new Random()).games.size());
    }
}
