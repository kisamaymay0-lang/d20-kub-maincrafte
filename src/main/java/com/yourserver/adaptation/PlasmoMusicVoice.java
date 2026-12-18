package com.yourserver.adaptation;

import org.bukkit.Location;
import su.plo.slib.api.server.position.ServerPos3d;
import su.plo.voice.api.addon.AddonInitializer;
import su.plo.voice.api.addon.InjectPlasmoVoice;
import su.plo.voice.api.addon.annotation.Addon;
import su.plo.voice.api.server.PlasmoVoiceServer;
import su.plo.voice.api.server.audio.line.ServerSourceLine;
import su.plo.voice.api.server.audio.provider.AudioFrameProvider;
import su.plo.voice.api.server.audio.provider.AudioFrameResult;
import su.plo.voice.api.server.audio.source.AudioSender;
import su.plo.voice.api.server.audio.source.ServerStaticSource;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Музыка через Plasmo Voice: звук не лежит ни в каком ресурспаке, а стримится
 * клиентам кадрами Opus — как обычный голос. Слышно только тем, у кого стоит мод
 * Plasmo Voice и включён голосовой чат, зато пак пересобирать не нужно вовсе.
 *
 * <p>Источник — «статический» (точка в мире), поэтому клиент сам делает затухание
 * по расстоянию и панораму, как у ванильной пластинки.
 */
@Addon(id = "f8_music", name = "Музыка F8", version = "10.40", authors = {"F8"})
public final class PlasmoMusicVoice implements MusicVoiceBridge, AddonInitializer {

    @InjectPlasmoVoice private PlasmoVoiceServer voice;

    private volatile ServerSourceLine line;
    private final Map<Long, Playback> playing = new ConcurrentHashMap<>();

    private record Playback(ServerStaticSource source, AudioSender sender, java.util.concurrent.atomic.AtomicBoolean stopped) {
        void stop() {
            stopped.set(true);
            try {
                sender.stop();
            } finally {
                source.remove();
            }
        }
    }

    public PlasmoMusicVoice() {
    }

    @Override
    public void initialize() {
        PlasmoVoiceServer.getAddonsLoader().load(this);
    }

    @Override
    public void onAddonInitialize() {
        line = voice.getSourceLineManager()
                .createBuilder(this, "f8_music", "Музыка блоков",
                        "minecraft:textures/item/music_disc_cat.png", 0)
                .setDefaultVolume(1.0)
                .build();
    }

    @Override
    public boolean available() {
        return voice != null && line != null;
    }

    @Override
    public void play(long id, Location location, List<byte[]> frames, int distance) {
        if (!available() || location == null || location.getWorld() == null
                || frames == null || frames.isEmpty()) {
            return;
        }
        stop(id);

        ServerPos3d position = new ServerPos3d(
                voice.getMinecraftServer().getWorld(location.getWorld()),
                location.getX(), location.getY(), location.getZ());

        ServerStaticSource source = line.createStaticSource(position, true);
        source.setIconVisible(false);
        source.setName("Музыка");

        AtomicInteger next = new AtomicInteger();
        var stopped = new java.util.concurrent.atomic.AtomicBoolean();
        AudioFrameProvider provider = () -> {
            try {
                int index = next.getAndIncrement();
                if (stopped.get() || index >= frames.size()) {
                    return AudioFrameResult.Finished.INSTANCE;
                }
                // encrypt бросает проверяемое EncryptionException — кадр просто пропускаем.
                return new AudioFrameResult.Provided(voice.getDefaultEncryption().encrypt(frames.get(index)));
            } catch (Exception error) {
                return AudioFrameResult.Finished.INSTANCE;
            }
        };

        AudioSender sender = source.createAudioSender(provider, (short) Math.max(1, distance));
        Playback playback = new Playback(source, sender, stopped);
        playing.put(id, playback);
        sender.onStop(() -> {
            // A delayed callback from the previous source must not detach its replacement.
            playing.remove(id, playback);
            if (!stopped.getAndSet(true)) source.remove();
        });
        sender.start();
    }

    @Override
    public void stop(long id) {
        Playback playback = playing.remove(id);
        if (playback != null) {
            try {
                playback.stop();
            } catch (RuntimeException ignored) {
                // источник уже мог быть снят голосовым чатом
            }
        }
    }

    @Override
    public void stopAll() {
        playing.keySet().forEach(this::stop);
        playing.clear();
    }

    @Override
    public void onAddonShutdown() {
        stopAll();
        line = null;
        if (voice != null) {
            voice.getEventBus().unregister(this);
            voice.getSourceLineManager().unregister("f8_music");
        }
    }

    @Override
    public void close() {
        PlasmoVoiceServer.getAddonsLoader().unload(this);
        onAddonShutdown();
    }
}
