package com.yourserver.adaptation;

import org.bukkit.Location;

import java.util.List;

/**
 * Мост к голосовому чату. Реализация ({@link PlasmoMusicVoice}) грузится только
 * если Plasmo Voice стоит, поэтому здесь нет ни одного его класса.
 */
interface MusicVoiceBridge {

    void initialize();

    boolean available();

    /** Начать трек в точке: {@code frames} — уже готовые кадры Opus по 20 мс. */
    void play(long id, Location location, List<byte[]> frames, int distance);

    void stop(long id);

    void stopAll();

    void close();
}
