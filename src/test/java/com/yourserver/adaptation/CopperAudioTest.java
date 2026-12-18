package com.yourserver.adaptation;

import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CopperAudioTest {
    @Test void breakdownAndRepairKeepCassettePosition() {
        var frames = IntStream.range(0, 600).mapToObj(i -> new byte[]{(byte)i}).toList();
        var audio = new CopperAudio();
        audio.wear = 3;
        audio.fullyOxidized = true;
        var out = audio.playback(frames, frames, 3);
        assertEquals(frames.size(), out.size());
        int i = 0;
        while (i < 250 && out.get(i) == frames.get(i)) i++;
        assertTrue(i >= 100 && i <= 222);
        audio.wear = 0;
        for (++i; i < frames.size(); i++) assertSame(frames.get(i), out.get(i));
    }
}
