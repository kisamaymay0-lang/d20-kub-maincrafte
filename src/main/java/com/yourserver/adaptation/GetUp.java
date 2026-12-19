package com.yourserver.adaptation;

import java.util.*;
import net.kyori.adventure.text.Component;
import static net.kyori.adventure.text.format.NamedTextColor.*;

/** One tick per server tick. Retries never extend the current game's deadline. */
final class GetUp {
    enum Game { TIMING, BALANCE, SEQUENCE, RHYTHM, RISE }
    enum Tone { BEAT, COUNT, HIT, MISS, WIN, START }
    static final int W = 1, A = 2, S = 4, D = 8, SHIFT = 16;
    private static final String[] KEYS = {"W", "A", "S", "D", "Shift"};
    private static final int LIMIT = 600, BEAT = 10, WINDOW = 2, HALF = 20;
    final List<Game> games;
    private final int[] sequence;
    private int lock, index, previous = SHIFT, countdown, elapsed, time, progress, rest, hits;
    private double position, velocity, target;
    private boolean lifting, waiting = true, expired, armed;
    Tone tone;

    GetUp(DrunkStage stage, Random random) {
        int count = switch (stage) {
            case BLACKOUT, RUINED -> 5;
            case COLLAPSING -> 4;
            case LOST -> 3;
            case REELING, EDGE -> 2;
            default -> 1;
        };
        var all = new ArrayList<>(Arrays.asList(Game.values()));
        Collections.shuffle(all, random);
        games = List.copyOf(all.subList(0, count));
        sequence = new int[7 + count];
        for (int i = 0; i < sequence.length; i++) sequence[i] = random.nextInt(KEYS.length);
    }

    private void reset() {
        lock = progress = time = hits = rest = 0;
        lifting = false;
        position = velocity = target = 0;
    }

    private void miss() {
        reset();
        rest = 14;
        tone = Tone.MISS;
    }

    private int cell() { return (int) Math.round(position * HALF); }
    private int center() { return (int) Math.round(target * HALF); }
    private boolean inside() { return Math.abs(cell() - center()) <= 2; }

    private Component gauge() {
        var bar = Component.text();
        for (int i = -HALF; i <= HALF; i++) {
            boolean safe = Math.abs(i - center()) <= 2;
            bar.append(i == cell() ? Component.text("◆", safe ? GREEN : AQUA)
                    : Component.text(safe ? "!" : "|", safe ? YELLOW : DARK_GRAY));
        }
        return bar.build();
    }

    private Component line(String text) { return Component.text(text, AQUA); }

    Component prompt() {
        if (waiting) return Component.text(expired ? "Время вышло!  " : "", RED)
                .append(Component.text(expired ? "Shift — начать заново" : "Нажмите Shift, чтобы попробовать встать", YELLOW));
        if (countdown > 0) return Component.text("Следующая игра  •  " + ((countdown + 19) / 20), GOLD);
        if (!armed) return line("Отпустите клавиши движения и Shift");
        var header = Component.text((index + 1) + "/" + games.size() + "  ", GRAY);
        Component body = rest > 0 ? Component.text("Промах! Ещё раз", RED) : switch (games.get(index)) {
            case TIMING -> line("Shift " + hits + "/3  ").append(gauge());
            case BALANCE, RISE -> games.get(index) == Game.RISE && !lifting
                    ? line("Держите Shift  " + progress * 100 / 60 + "%")
                    : line("A ").append(gauge()).append(line(" D  " + progress * 100 / 60 + "%"));
            case SEQUENCE -> {
                var row = Component.text();
                for (int i = 0; i < sequence.length; i++) {
                    String key = KEYS[sequence[i]];
                    row.append(Component.text(i < progress ? "✓ " : i == progress ? "[" + key + "] " : key + " ",
                            i < progress ? GREEN : i == progress ? YELLOW : GRAY));
                }
                yield row.build();
            }
            case RHYTHM -> time < 4 * BEAT - WINDOW ? line("Слушайте ритм  •  " + (time / BEAT + 1) + "/4")
                    : line("Shift в такт  " + hits + "/8  ").append(Component.text(
                            Math.abs(time - (4 + hits) * BEAT) <= WINDOW ? "◆ ЖМИ" : "◇", YELLOW));
        };
        return header.append(body).append(Component.text("  " + ((LIMIT - elapsed + 19) / 20) + "с", elapsed >= 500 ? RED : GOLD));
    }

    boolean tick(int keys) {
        tone = null;
        int pressed = keys & ~previous;
        previous = keys;
        if (waiting) {
            if ((pressed & SHIFT) == 0) return false;
            waiting = expired = armed = false;
            tone = Tone.START;
            return false;
        }
        if (countdown > 0) {
            if (--countdown % 20 == 0) tone = countdown == 0 ? Tone.START : Tone.COUNT;
            return false;
        }
        if (++elapsed >= LIMIT) {
            index = elapsed = 0;
            waiting = expired = true;
            reset();
            tone = Tone.MISS;
            return false;
        }
        if (!armed) {
            armed = keys == 0;
            return false;
        }
        if (rest > 0) { rest--; return false; }
        boolean done = false;
        switch (games.get(index)) {
            case TIMING -> {
                boolean wasInside = time > 0 && inside();
                target = .62 * Math.sin(time * .052);
                position = -Math.cos(time * .098);
                if (lock > 0) { lock--; break; }
                if ((pressed & SHIFT) != 0) {
                    if (!inside() && !wasInside) { miss(); return false; }
                    tone = Tone.HIT;
                    done = ++hits == 3;
                    // Force a new pass rather than three taps on one crossing.
                    if (!done) lock = 6;
                }
            }
            case BALANCE, RISE -> {
                if (games.get(index) == Game.RISE && !lifting) {
                    progress = (keys & SHIFT) != 0 ? progress + 1 : 0;
                    if (progress > 0 && progress % 20 == 0) tone = Tone.HIT;
                    if (progress == 60) { lifting = true; progress = time = 0; }
                    break;
                }
                target = .54 * Math.sin(time * .048);
                int direction = ((keys & D) != 0 ? 1 : 0) - ((keys & A) != 0 ? 1 : 0);
                velocity = .8 * velocity + direction * .026 + .005 * Math.sin(time * .16);
                position += velocity;
                if (Math.abs(position) > 1) { miss(); return false; }
                if (inside()) {
                    if (++progress % 15 == 0) tone = Tone.HIT;
                } else if (time % 3 == 0 && progress > 0) progress--;
                done = progress >= 60;
            }
            case SEQUENCE -> {
                if (pressed != 0) {
                    if (pressed != (1 << sequence[progress])) { miss(); return false; }
                    tone = Tone.HIT;
                    done = ++progress == sequence.length;
                }
            }
            case RHYTHM -> {
                if (time % BEAT == 0) tone = Tone.BEAT;
                int delta = time - (4 + hits) * BEAT;
                if (delta > WINDOW || ((pressed & SHIFT) != 0 && delta < -WINDOW)) {
                    miss();
                    return false;
                }
                if ((pressed & SHIFT) != 0) done = ++hits == 8;
            }
        }
        time++;
        if (!done) return false;
        tone = Tone.WIN;
        reset();
        elapsed = 0;
        armed = false;
        countdown = 60;
        return ++index == games.size();
    }
}
