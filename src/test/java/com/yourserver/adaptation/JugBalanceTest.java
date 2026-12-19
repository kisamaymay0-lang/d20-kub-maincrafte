package com.yourserver.adaptation;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class JugBalanceTest {
    private int untilDrop(float angle, double load, boolean crouch) {
        var balance = new JugBalance(angle, 0, true);
        int ticks = 0;
        while (balance.tilt() < 1 && ticks < 1000) {
            balance.step(angle, 0, load, crouch, false, true, 0, 0);
            ticks++;
        }
        return ticks;
    }

    @Test void inclineWeightAndCrouch() {
        assertEquals(1000, untilDrop(20, 1, false));
        assertTrue(untilDrop(50, 0, false) > untilDrop(85, 0, false));
        assertTrue(untilDrop(60, 0, false) > untilDrop(60, 1, false));
        assertTrue(untilDrop(60, 1, true) > untilDrop(60, 1, false));
        assertEquals(untilDrop(-60, 1, false), untilDrop(60, 1, false));
    }

    @Test void recoverAndWrapYaw() {
        var balance = new JugBalance(60, 179, true);
        for (int i = 0; i < 10; i++) balance.step(60, -179, 0, false, false, true, 0, 0);
        assertEquals(0, balance.side, 1e-6);
        double offset = balance.forward;
        balance.step(0, -179, 0, false, false, true, 0, 0);
        assertTrue(balance.forward > 0 && balance.forward < offset);
        for (int i = 0; i < 30; i++) balance.step(0, -179, 0, false, false, true, 0, 0);
        assertEquals(0, balance.tilt(), 1e-6);
    }

    @Test void hardLandingCanDislodgeFullJug() {
        var balance = new JugBalance(0, 0, false);
        balance.step(0, 0, 1, false, false, false, -1, 8);
        balance.step(0, 0, 1, false, false, true, 0, 0);
        assertTrue(balance.tilt() >= 1);
    }
}
