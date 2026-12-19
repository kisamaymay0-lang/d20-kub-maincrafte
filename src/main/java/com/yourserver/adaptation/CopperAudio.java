package com.yourserver.adaptation;

import java.util.AbstractList;
import java.util.List;
import java.util.HashMap;
import java.util.concurrent.CompletableFuture;
import java.util.function.IntFunction;
import java.util.concurrent.ThreadLocalRandom;

/** Main thread sets wear; the voice sender reads it without accessing Bukkit. */
final class CopperAudio {
    volatile int wear;
    volatile boolean fullyOxidized;
    int repairTicks;
    int filterLevel;

    void refresh(int level) {
        // Prepare the oxidized stream even when a temporary repair masks it.
        filterLevel = level;
        wear = repairTicks > 0 ? 0 : level;
    }

    void resetRepair() {
        repairTicks = 0;
        wear = filterLevel;
    }

    static boolean longSilence(int mode, int roll) {
        return mode == 4 && roll < 4;
    }

    static String filter(int level) {
        return switch (level) {
            case 1 -> "vibrato=f=0.7:d=0.02";
            case 2 -> "vibrato=f=0.8:d=0.07,lowpass=f=5800,tremolo=f=0.6:d=0.25";
            case 3 -> "vibrato=f=0.9:d=0.15,lowpass=f=3000,tremolo=f=0.7:d=0.55,acrusher=bits=7";
            default -> "anull";
        };
    }

    // Keep cassette timing: repeat short slices in place, never extend the song.
    List<byte[]> playback(List<byte[]> clean, List<byte[]> aged, int level) {
        return playback(clean, aged, level, ignored -> CompletableFuture.completedFuture(null));
    }

    List<byte[]> playback(List<byte[]> clean, List<byte[]> aged, int level,
                          IntFunction<CompletableFuture<List<byte[]>>> load) {
        // Per song, accessed only by its audio sender. Never wait for ffmpeg here.
        var variants = new HashMap<Integer, CompletableFuture<List<byte[]>>>();
        variants.put(level, CompletableFuture.completedFuture(aged));
        return new AbstractList<>() {
            List<byte[]> fallback = aged;
            int start, end, nextFault = -1, slice, previousMode = -1;
            boolean intermittent;

            // One packet is 20 ms. Schedule by playback position, not server ticks.
            private int interval(int mode) {
                var rng = ThreadLocalRandom.current();
                return switch (mode) {
                    case 1 -> rng.nextInt(750, 1251);
                    case 2 -> rng.nextInt(150, 301);
                    case 3 -> rng.nextInt(75, 151); // Weather boost, not fully oxidized.
                    case 4 -> rng.nextInt(25, 76);
                    default -> 0;
                };
            }

            private void breakdown(int frame, int mode) {
                var rng = ThreadLocalRandom.current();
                int roll = rng.nextInt(100);
                start = frame;
                mute = roll < 30;
                intermittent = roll >= 30 && roll < 50;
                slice = rng.nextInt(2, 7);
                if (mute) {
                    end = frame + (longSilence(mode, roll) ? rng.nextInt(30, 51) : rng.nextInt(3, 16));
                } else if (intermittent) {
                    slice = rng.nextInt(2, 5);
                    end = frame + slice * 2 * rng.nextInt(2, 4);
                } else if (mode == 4 && roll >= 98) {
                    end = frame + rng.nextInt(100, 151);
                } else if (mode == 4 && roll >= 93) {
                    end = frame + rng.nextInt(35, 61);
                } else {
                    end = frame + slice * rng.nextInt(slice == 2 ? 3 : 2, 6);
                }
                // Always leave a clean stretch after a longer jam.
                nextFault = Math.max(frame + interval(mode), end + 10);
            }

            boolean mute;
            final byte[] silence = {(byte) 0xf8, (byte) 0xff, (byte) 0xfe};

            public int size() { return clean.size(); }
            public byte[] get(int i) {
                int current = wear;
                int mode = current == 3 && fullyOxidized ? 4 : current;
                if (mode != previousMode) {
                    previousMode = mode;
                    end = 0;
                    nextFault = i + interval(mode);
                }
                if (current == 0) {
                    return clean.get(i);
                }
                if (i >= nextFault) breakdown(i, mode);
                if (i < end) {
                    if (mute) return silence;
                    if (intermittent) {
                        if (((i - start) / slice) % 2 == 0) return silence;
                    } else {
                        i = start + (i - start) % slice;
                    }
                }
                var pending = variants.computeIfAbsent(current, load::apply);
                var ready = pending.getNow(null);
                if (ready != null) fallback = ready;
                return i < fallback.size() ? fallback.get(i) : clean.get(i);
            }
        };
    }
}
