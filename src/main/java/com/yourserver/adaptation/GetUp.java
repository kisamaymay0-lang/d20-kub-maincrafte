package com.yourserver.adaptation;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/** One round per fall. The server supplies logical controls once per tick. */
final class GetUp {
    enum Game { TIMING, BALANCE, SEQUENCE, RHYTHM, HORIZON, RISE }
    static final int W = 1, A = 2, S = 4, D = 8, SHIFT = 16;
    private static final String[] KEYS = {"W", "A", "S", "D", "Shift"};
    final List<Game> games;
    private final int[] sequence;
    private int index, previous, time, progress, failures, rest, lastTap = -1;
    private double position, velocity;
    private boolean lifting, ready;
    private String prompt = "";

    GetUp(DrunkStage stage, Random random) {
        int count = switch (stage) {
            case BLACKOUT -> 6;
            case RUINED -> 5;
            case COLLAPSING -> 4;
            case LOST -> 3;
            case REELING, EDGE -> 2;
            default -> 1;
        };
        var all = new ArrayList<>(Arrays.asList(Game.values()));
        Collections.shuffle(all, random);
        games = List.copyOf(all.subList(0, count));
        sequence = new int[3 + count / 2];
        for (int i = 0; i < sequence.length; i++) sequence[i] = random.nextInt(KEYS.length);
        reset();
    }

    private void reset() {
        progress = time = 0;
        lifting = false;
        lastTap = -1;
        position = .52;
        velocity = 0;
    }

    private void miss() {
        failures = Math.min(4, failures + 1);
        reset();
        rest = 14;
        prompt = "Не вышло… Ещё раз!";
    }

    private String gauge(double limit) {
        int cursor = (int) Math.round(position * 10);
        StringBuilder bar = new StringBuilder();
        for (int i = -10; i <= 10; i++) bar.append(i == cursor ? '◆' : Math.abs(i) <= limit * 10 ? '▰' : '·');
        return bar.toString();
    }

    String prompt() { return (index + 1) + "/" + games.size() + "  " + prompt; }

    boolean tick(int keys, float pitch) {
        if (index >= games.size()) return true;
        int pressed = keys & ~previous;
        previous = keys;
        if (!ready) {
            ready = keys == 0;
            prompt = "Отпустите Shift и клавиши движения";
            return false;
        }
        if (rest > 0) { rest--; return false; }
        time++;
        boolean shift = (keys & SHIFT) != 0;
        boolean done = false;
        switch (games.get(index)) {
            case TIMING -> {
                double target = .3 + failures * .1;
                position = Math.sin(time * .095 - Math.PI / 2);
                prompt = "Shift в центре  " + gauge(target);
                if ((pressed & SHIFT) != 0) {
                    if (Math.abs(position) <= target) done = true;
                    else miss();
                }
            }
            case BALANCE, RISE -> {
                if (games.get(index) == Game.RISE && !lifting) {
                    progress = shift ? progress + 1 : 0;
                    prompt = "Зажмите Shift: " + progress * 5 + "%";
                    if (progress >= 20) { lifting = true; progress = time = 0; }
                    break;
                }
                int direction = ((keys & D) != 0 ? 1 : 0) - ((keys & A) != 0 ? 1 : 0);
                velocity = .79 * velocity + direction * .014 + .0035 * Math.sin(time * .16);
                position += velocity;
                double target = .32 + failures * .04;
                int goal = lifting ? 24 : 32;
                progress = Math.clamp(progress + (Math.abs(position) <= target ? 1 : -1), 0, goal);
                prompt = "A « " + gauge(target) + " » D  " + progress * 100 / goal + "%";
                if (Math.abs(position) > 1) miss();
                else done = progress == goal;
            }
            case SEQUENCE -> {
                if (pressed != 0) {
                    if (pressed != (1 << sequence[progress])) { miss(); break; }
                    if (++progress == sequence.length) { done = true; break; }
                }
                StringBuilder text = new StringBuilder("По очереди: ");
                for (int i = 0; i < sequence.length; i++) {
                    String key = KEYS[sequence[i]];
                    text.append(i < progress ? "✓" : i == progress ? "[" + key + "]" : key).append(' ');
                }
                prompt = text.toString();
            }
            case RHYTHM -> {
                int tolerance = 4 + failures;
                if ((pressed & SHIFT) != 0) {
                    if (lastTap >= 0 && Math.abs(time - lastTap - 12) > tolerance) { miss(); break; }
                    lastTap = time;
                    done = ++progress == 4;
                }
                if (lastTap >= 0 && time - lastTap > 12 + tolerance) { miss(); break; }
                prompt = "Ритм Shift  " + progress + "/4  " + (lastTap < 0 || time - lastTap >= 12 - tolerance ? "НАЖМИ" : "жди…");
            }
            case HORIZON -> {
                double target = 5 * Math.sin(time * .08);
                boolean aligned = Math.abs(pitch - target) <= 8 + 2 * failures;
                progress = aligned && shift ? progress + 1 : Math.max(0, progress - 2);
                prompt = "Зажмите Shift · " + (aligned ? "Держите горизонт" : pitch > target ? "Взгляд выше ↑" : "Взгляд ниже ↓")
                        + "  " + progress * 100 / 30 + "%";
                done = progress >= 30;
            }
        }
        if (done) {
            index++;
            reset();
            failures = 0;
            ready = false;
            rest = 10;
            prompt = "Получилось!";
        }
        return index == games.size();
    }
}
