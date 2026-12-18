package com.yourserver.adaptation;

import java.util.AbstractList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/** Main thread sets wear; the voice sender reads it without accessing Bukkit. */
final class CopperAudio {
    volatile int wear;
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
            int start, end;
            boolean mute;
            final byte[] silence = {(byte) 0xf8, (byte) 0xff, (byte) 0xfe};

            public int size() { return clean.size(); }
            public byte[] get(int i) {
                int current = wear;
                if (current == 0) {
                    end = 0;
                    return clean.get(i);
                }
                var random = ThreadLocalRandom.current();
                if (current >= 2 && i >= end && random.nextInt(current == 3 ? 350 : 950) == 0) {
                    start = i;
                    mute = current == 2 || random.nextBoolean();
                    end = i + (mute ? random.nextInt(5, 26) : 36);
                }
                if (current >= 2 && i < end) {
                    if (mute) return silence;
                    i = start + (i - start) % 12;
                }
                return current == level && i < aged.size() ? aged.get(i) : clean.get(i);
            }
        };
    }
}
