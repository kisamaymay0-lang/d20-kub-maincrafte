package com.yourserver.adaptation;

import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CopperAudioTest {
    @Test void scrapingKeepsFilteredAudioUntilNewStageIsReadyAtSamePosition() {
        var audio = new CopperAudio();
        var clean = IntStream.range(0, 6).mapToObj(i -> new byte[]{0}).toList();
        var oxidized = IntStream.range(0, 6).mapToObj(i -> new byte[]{3}).toList();
        var weathered = IntStream.range(0, 6).mapToObj(i -> new byte[]{2}).toList();
        var pending = new java.util.concurrent.CompletableFuture<java.util.List<byte[]>>();
        audio.refresh(3);
        var stream = audio.playback(clean, oxidized, 3, level -> {
            assertEquals(2, level);
            return pending;
        });
        assertSame(oxidized.get(0), stream.get(0));
        audio.refresh(2);
        assertSame(oxidized.get(1), stream.get(1));
        pending.complete(weathered);
        assertSame(weathered.get(2), stream.get(2));
        audio.refresh(0);
        assertSame(clean.get(3), stream.get(3));
        audio.refresh(3);
        assertSame(oxidized.get(4), stream.get(4));
    }

    @Test void restartEndsRepairAndRestoresFilteredFrames() {
        var audio = new CopperAudio();
        audio.repairTicks = 200;
        audio.refresh(3);
        var clean = java.util.List.of(new byte[]{1}, new byte[]{2});
        var aged = java.util.List.of(new byte[]{3}, new byte[]{4});
        var stream = audio.playback(clean, aged, audio.filterLevel);
        assertSame(clean.get(0), stream.get(0));
        audio.resetRepair();
        assertEquals(0, audio.repairTicks);
        assertSame(aged.get(1), stream.get(1));
    }

    @Test void longSilenceOnlyOnFullyOxidizedCopper() {
        for (int mode = 0; mode <= 4; mode++) {
            int count = 0;
            for (int roll = 0; roll < 100; roll++) if (CopperAudio.longSilence(mode, roll)) count++;
            assertEquals(mode == 4 ? 4 : 0, count);
        }
    }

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
