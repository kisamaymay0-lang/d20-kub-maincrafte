package com.yourserver.adaptation;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CassetteFaultTest {
    @Test void startupOddsAndOutcomes() {
        for (int wear = 0; wear <= 3; wear++) {
            int jams = 0;
            for (int roll = 0; roll < 100; roll++) {
                if (CassetteFault.startup(wear, roll, 0) != CassetteFault.NONE) jams++;
            }
            assertEquals(wear * 2, jams);
        }
        assertEquals(CassetteFault.STOP, CassetteFault.startup(3, 5, 74));
        assertEquals(CassetteFault.EJECT, CassetteFault.startup(3, 5, 98));
        assertEquals(CassetteFault.BREAK, CassetteFault.startup(3, 5, 99));
    }

    @Test void onlyFinalStageLosesTapesDuringPlayback() {
        for (int wear = 0; wear < 3; wear++) assertEquals(CassetteFault.NONE, CassetteFault.running(wear, 0));
        assertEquals(CassetteFault.BREAK, CassetteFault.running(3, 0));
        assertEquals(CassetteFault.EJECT, CassetteFault.running(3, 20));
        assertEquals(CassetteFault.NONE, CassetteFault.running(3, 21));
    }
}
