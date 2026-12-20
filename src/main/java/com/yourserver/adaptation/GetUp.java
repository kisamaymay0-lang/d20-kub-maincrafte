package com.yourserver.adaptation;

import java.util.Random;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

/** Balance attempt, updated once per server tick. Positions are in track cells. */
final class GetUp {
    enum Tone { HIT, WIN, START }
    static final int A = 2, D = 8, SHIFT = 16;
    private static final int RADIUS = 12, DOTS = 15;
    /** Ширина зелёной зоны в клетках и её края: {@code low..high} от курсора. */
    private final int low, high;
    private final int goal;
    private final Random random;
    private final double phase;
    private double destination;
    private int changeAt;
    private int keys = SHIFT, age;
    private double position, velocity, target, progress;
    private boolean active;
    Tone tone;

    GetUp(DrunkStage stage, Random random) {
        this(stage, random, 5, 0);
    }

    /**
     * @param zone    сколько клеток зелёной зоны, минимум 2 (только края)
     * @param seconds сколько секунд нужно держать ползунок, 0 — как у стадии
     */
    GetUp(DrunkStage stage, Random random, int zone, int seconds) {
        int cells = Math.clamp(zone, 2, RADIUS * 2 + 1);
        low = -(cells / 2);
        high = low + cells - 1;
        int stageGoal = switch (stage) {
            case BLACKOUT -> 100;
            case RUINED -> 80;
            case COLLAPSING -> 60;
            case LOST -> 50;
            case REELING -> 40;
            case EDGE -> 30;
            default -> 20;
        };
        goal = seconds > 0 ? Math.clamp(seconds, 1, 300) * 20 : stageGoal;
        this.random = random;
        phase = random.nextDouble() * Math.PI * 2;
    }

    int dots() { return (int) (progress * DOTS / goal); }

    /** Идёт ли попытка: до первого Shift подсказка другая. */
    boolean started() { return active; }

    boolean tick(int input) {
        tone = null;
        boolean start = (input & SHIFT) != 0 && (keys & SHIFT) == 0;
        keys = input;
        if (!active) {
            if (start) {
                active = true;
                tone = Tone.START;
                position = velocity = progress = 0;
                age = 0;
                target = 0;
            }
            return false;
        }
        age++;
        // Cap fatigue after 20 seconds so a long attempt remains playable.
        double fatigue = Math.min(1, age / 400.0);
        // Horizontal gravity: D lifts, releasing it lets the zone fall, A pulls harder.
        double thrust = (input & D) != 0 ? .105 : (input & A) != 0 ? -.16 : -.065;
        double drift = Math.sin(age * .11 + phase) + .5 * Math.sin(age * .047);
        velocity = Math.clamp(velocity * (.87 + .07 * fatigue) + thrust * (1 + .25 * fatigue)
                + drift * (.008 + .024 * fatigue), -1.1, 1.1);
        position += velocity;
        int limit = Math.max(0, RADIUS - Math.max(-low, high) - 1); // leave both decorative caps intact
        if (Math.abs(position) > limit) {
            position = Math.copySign(limit, position);
            velocity *= -.43;
        }
        if (age >= changeAt) {
            destination = random.nextInt(-limit, limit + 1);
            changeAt = age + random.nextInt(20, 49);
        }
        target += Math.clamp((destination - target) * .13, -.43, .43);
        int before = dots();
        int offset = (int) Math.round(position) - (int) Math.round(target);
        if (offset >= low && offset <= high) {
            progress++;
        } else {
            progress = Math.max(0, progress - goal * .0025);
        }
        if (progress >= goal) {
            tone = Tone.WIN;
            return true;
        }
        if (dots() > before) tone = Tone.HIT;
        return false;
    }

    // Bitmap advances include one extra pixel. Cancel it for seamless tiles.
    private static void tile(StringBuilder row, int id) {
        row.append((char) (0xe100 + id)).append('\ue11f');
    }

    Component prompt() {
        if (!active) return Component.text("Shift — встать", NamedTextColor.YELLOW);
        var row = new StringBuilder();
        tile(row, (keys & A) == 0 ? 1 : 2);
        row.append('\ue122');
        int center = (int) Math.round(position);
        for (int i = -RADIUS; i <= RADIUS; i++) {
            int offset = i - center;
            tile(row, i == -RADIUS ? 5 : i == RADIUS ? 7 : offset < low || offset > high ? 6
                    : offset == low ? 8 : offset == high ? 10 : 9);
        }
        row.append('\ue122');
        tile(row, (keys & D) == 0 ? 3 : 4);
        // Rewind from x=120 to cursor, then to x=30 for the 60px progress row.
        int x = 58 + 4 * (int) Math.round(target);
        row.append("\ue11c".repeat((122 - x) / 4)).append('\ue122');
        tile(row, 11);
        int shift = (30 - x - 4) / 4;
        row.append((shift < 0 ? "\ue11c" : "\ue124").repeat(Math.abs(shift)));
        for (int i = 0; i < DOTS; i++) tile(row, i < dots() ? 12 : 13);
        row.append("\ue124".repeat(7)).append('\ue122');
        return Component.text(row.toString()).font(Key.key("f8resurs", "balance"));
    }
}
