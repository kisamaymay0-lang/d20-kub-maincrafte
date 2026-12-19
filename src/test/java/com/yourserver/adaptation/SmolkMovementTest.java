package com.yourserver.adaptation;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SmolkMovementTest {
    @Test void turnsByShortestArc() {
        assertEquals(-35f, SmolkMovement.heading(0, 1, 0));
        assertEquals(180f, SmolkMovement.heading(179, 0, -1));
        assertEquals(0f, SmolkMovement.heading(12, 0, 1));
    }
    @Test void leapsOnlyUpToNearbyTargets() {
        assertEquals(0, SmolkMovement.launch(0, 3));
        assertEquals(.78, SmolkMovement.launch(3, 3));
        assertEquals(.78, SmolkMovement.launch(12, 0));
        assertTrue(SmolkMovement.launch(1, .1) > 0);
        assertEquals(0, SmolkMovement.launch(2, 6));
        assertTrue(SmolkMovement.launch(2, 3) > SmolkMovement.launch(1, 3));
    }
}
