package com.yourserver.adaptation;

import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CopperAudioTest {
    @Test void firstGlitchFollowsWearSchedule() {
        var frames = IntStream.range(0, 1400).mapToObj(i -> new byte[]{(byte)i}).toList();
        int[] min = {1400, 750, 150, 75};
        int[] max = {1400, 1250, 300, 150};
        for (int wear = 0; wear <= 3; wear++) {
            var audio = new CopperAudio();
            audio.wear = wear;
            var out = audio.playback(frames, frames, wear);
            int i = 0;
            while (i < frames.size() && out.get(i) == frames.get(i)) i++;
            assertTrue(i >= min[wear] && i <= max[wear] + 6);
        }
    }

    @Test void breakdownAndRepairKeepCassettePosition() {
        var frames = IntStream.range(0, 600).mapToObj(i -> new byte[]{(byte)i}).toList();
        var audio = new CopperAudio();
        audio.wear = 3;
        audio.fullyOxidized = true;
        var out = audio.playback(frames, frames, 3);
        assertEquals(frames.size(), out.size());
        int i = 0;
        while (i < 250 && out.get(i) == frames.get(i)) i++;
        assertTrue(i >= 25 && i <= 81);
        audio.wear = 0;
        for (++i; i < frames.size(); i++) assertSame(frames.get(i), out.get(i));
    }
}
