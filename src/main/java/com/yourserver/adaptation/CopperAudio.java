package com.yourserver.adaptation;

import java.util.AbstractList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/** Main thread sets wear; the voice sender reads it without accessing Bukkit. */
final class CopperAudio {
    volatile int wear;
    volatile boolean fullyOxidized;
    int repairTicks;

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
        return new AbstractList<>() {
            int start, end, nextFault = -1, slice, previousMode = -1;
            boolean intermittent;

            // One packet is 20 ms. Schedule by playback position, not server ticks.
            private void breakdown(int frame) {
                var rng = ThreadLocalRandom.current();
                int roll = rng.nextInt(100);
                start = frame;
                mute = roll < 30;
                intermittent = roll >= 30 && roll < 50;
                if (mute) {
                    end = frame + rng.nextInt(15, 91);
                } else if (intermittent) {
                    slice = rng.nextInt(5, 11);
                    end = frame + slice * 2 * rng.nextInt(3, 6);
                } else if (roll >= 93) {
                    slice = rng.nextInt(20, 23);
                    end = frame + rng.nextInt(200, 251);
                } else {
                    slice = rng.nextInt(4, 23);
                    end = frame + slice * rng.nextInt(3, Math.min(9, 150 / slice) + 1);
                }
                nextFault = Math.max(frame + rng.nextInt(100, 201), end + 25);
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
                    nextFault = mode == 4 ? i + ThreadLocalRandom.current().nextInt(100, 201) : -1;
                }
                if (current == 0) {
                    return clean.get(i);
                }
                var random = ThreadLocalRandom.current();
                if (mode == 4) {
                    if (i >= nextFault) breakdown(i);
                    if (i < end) {
                        if (mute) return silence;
                        if (intermittent) {
                            if (((i - start) / slice) % 2 == 0) return silence;
                        } else {
                            i = start + (i - start) % slice;
                        }
                    }
                } else if (current >= 2 && i >= end && random.nextInt(current == 3 ? 350 : 950) == 0) {
                    start = i;
                    mute = current == 2 || random.nextBoolean();
                    end = i + (mute ? random.nextInt(5, 26) : 36);
                }
                if (mode != 4 && current >= 2 && i < end) {
                    if (mute) return silence;
                    i = start + (i - start) % 12;
                }
                return current == level && i < aged.size() ? aged.get(i) : clean.get(i);
            }
        };
    }
}
