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

    @Test void damageAccumulatesButOneStrikeCannotDropStableJug() {
        var jug = new JugBalance(0, 0, true);
        jug.hit(20);
        assertEquals(.85, jug.tilt());
        jug.hit(1);
        assertTrue(jug.tilt() > 1);
    }

    @Test void inclineWeightAndCrouch() {
        assertEquals(1000, untilDrop(8, 1, false));
        assertEquals(1000, untilDrop(-8, 1, false));
        assertTrue(untilDrop(12, 1, false) < 1000);
        assertTrue(untilDrop(12, 1, false) > untilDrop(20, 1, false));
        assertTrue(untilDrop(20, 1, false) > untilDrop(50, 1, false));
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

    @Test void slowDriftStartsImmediatelyOutsideHorizon() {
        var balance = new JugBalance(-9, 0, true);
        balance.step(-9, 0, 0, false, false, true, 0, 0);
        assertTrue(balance.forward < 0 && balance.forward > -.001);
    }

    @Test void fallingPastFourBlocksDropsEvenEmptyJugBeforeLanding() {
        var balance = new JugBalance(0, 0, false);
        balance.step(0, 0, 0, true, false, false, -1, 4);
        assertEquals(0, balance.tilt());
        balance.step(0, 0, 0, true, false, false, -1, 4.01);
        assertTrue(balance.tilt() >= 1);
    }
}
