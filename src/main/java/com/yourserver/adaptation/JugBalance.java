package com.yourserver.adaptation;

/** One update per server tick. Positive offset means sliding towards the face. */
final class JugBalance {
    double forward, side;
    private float pitch, yaw;
    private boolean grounded;
    private double fall;

    JugBalance(float pitch, float yaw, boolean grounded) {
        this.pitch = pitch;
        this.yaw = yaw;
        this.grounded = grounded;
    }

    double tilt() { return Math.hypot(forward, side); }

    void hit(double damage) {
        if (damage <= 0) return;
        double gain = damage <= 2 ? .25 : damage <= 4 ? .4 : damage <= 8 ? .55 : damage <= 12 ? .7 : .85;
        double offset = tilt();
        if (offset == 0) forward = gain;
        else {
            forward *= (offset + gain) / offset;
            side *= (offset + gain) / offset;
        }
    }

    void step(float angle, float heading, double fullness, boolean crouch, boolean sprint,
              boolean onGround, double vertical, double fallDistance) {
        // A long fall knocks even an empty jug off before landing, regardless of stance.
        if (!onGround && fallDistance > 4.0) {
            forward = Math.copySign(1.0, forward == 0 ? angle : forward);
            return;
        }
        double weight = (0.75 + 1.25 * fullness) * (crouch ? .45 : sprint ? 1.15 : 1);
        double turn = Math.IEEEremainder(heading - yaw, 360);
        // Slow drift just outside the horizon; steeper angles accelerate past 25 degrees.
        double degrees = Math.abs(angle);
        double drift = Math.clamp((degrees - 8) / 17.0, 0.0, 1.0);
        double incline = Math.max(0, (degrees - 25) / 65.0);
        double slide = .004 * drift + .141 * Math.pow(incline, 2.5);
        double jolt = 0;
        if (grounded && !onGround && vertical > .2) jolt = .055;
        if (!grounded && onGround) jolt = Math.min(1.25, Math.max(0, fall - 2) * .14);
        if (drift == 0) forward = recover(forward, .024);
        side = recover(side, .018);
        forward += weight * (Math.copySign(slide, angle) + impulse(angle - pitch, 10, .003)
                + Math.copySign(jolt, Math.abs(forward) > .05 ? forward : angle));
        side -= weight * impulse(turn, 15, .0025);
        pitch = angle;
        yaw = heading;
        grounded = onGround;
        fall = onGround ? 0 : Math.max(fall, fallDistance);
    }

    private static double impulse(double change, double threshold, double scale) {
        return Math.copySign(Math.max(0, Math.abs(change) - threshold) * scale, change);
    }

    private static double recover(double value, double amount) {
        return Math.copySign(Math.max(0, Math.abs(value) - amount), value);
    }
}
