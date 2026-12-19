package com.yourserver.adaptation;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.plugin.java.JavaPlugin;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.logging.Level;

/**
 * Проигрывание своей музыки через голосовой чат (Plasmo Voice).
 *
 * <p>Зачем: музыка в ресурспаке требует пересборки пака на каждый трек, и всем
 * игрокам приходится качать его заново. Plasmo Voice передаёт звук кадрами, поэтому
 * пак не нужен вообще: ни звуков, ни пересборки, ни скачивания.
 *
 * <p>Плата — слышат только те, у кого стоит мод и включён голосовой чат.
 */
final class VoiceMusic {

    private final JavaPlugin plugin;
    private final MusicPack pack;
    private final MusicSongs songs;

    private final Map<Long, Object> active = new ConcurrentHashMap<>();
    private final Map<String, List<byte[]>> cache = new LinkedHashMap<>(8, 0.75F, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, List<byte[]>> eldest) {
            return size() > 6;
        }
    };
    private final Set<String> loading = ConcurrentHashMap.newKeySet();
    private final ExecutorService decoder = Executors.newFixedThreadPool(2, task -> {
        Thread thread = new Thread(task, "f8-music-opus");
        thread.setDaemon(true);
        return thread;
    });

    private MusicVoiceBridge bridge;
    private volatile boolean stopping;

    VoiceMusic(JavaPlugin plugin, MusicPack pack, MusicSongs songs) {
        this.plugin = plugin;
        this.pack = pack;
        this.songs = songs;
        if (plugin.getServer().getPluginManager().isPluginEnabled("PlasmoVoice")) {
            try {
                bridge = (MusicVoiceBridge) Class.forName("com.yourserver.adaptation.PlasmoMusicVoice")
                        .getConstructor().newInstance();
                bridge.initialize();
                plugin.getLogger().info("Музыка: звук пойдёт через Plasmo Voice, ресурспак не нужен");
            } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
                plugin.getLogger().log(Level.WARNING,
                        "Plasmo Voice API недоступен; музыка остаётся в ресурспаке", error);
                if (bridge != null) {
                    try {
                        bridge.close();
                    } catch (RuntimeException | LinkageError ignored) {
                        // нечего чинить: аддон не поднялся
                    }
                }
                bridge = null;
            }
        } else {
            plugin.getLogger().info("Музыка: Plasmo Voice не найден — звук пойдёт через ресурспак");
        }
    }

    /** Номер трека из ключа звука {@code f8music:music.<номер>}; иначе {@code null}. */
    static String songIdOf(DiscTracks.Track track) {
        String key = track == null ? null : track.eventKey();
        String prefix = "f8music:music.";
        if (key == null || !key.startsWith(prefix)) return null;
        String id = key.substring(prefix.length());
        return id.isBlank() ? null : id;
    }

    /** Голосовой чат реально готов играть музыку. */
    boolean available() {
        MusicVoiceBridge current = bridge;
        return current != null && current.available();
    }

    /** Хотим ли играть через голос (по конфигу) и можем ли. */
    boolean enabled() {
        return "pack".equalsIgnoreCase(pack.backend()) == false && available();
    }

    void play(long sessionId, Location location, String songId, int distance, CopperAudio audio) {
        if (!enabled() || songId == null) return;
        Object token = new Object();
        active.put(sessionId, token);
        int level = audio.filterLevel;
        decoder.submit(() -> {
            List<byte[]> frames = framesOf(songId);
            if (frames == null || frames.isEmpty()) return;
            List<byte[]> aged = level == 0 ? frames : framesOf(songId, level);
            Bukkit.getScheduler().runTask(plugin, () -> {
                MusicVoiceBridge current = bridge;
                if (current == null || stopping || active.get(sessionId) != token) return;
                List<byte[]> stream = audio.playback(frames, aged == null ? frames : aged, level,
                        newLevel -> java.util.concurrent.CompletableFuture.supplyAsync(() ->
                                active.get(sessionId) == token ? framesOf(songId, newLevel) : null,
                                decoder).exceptionally(error -> null));
                current.play(sessionId, location.clone(), stream, distance);
            });
        });
    }

    void stop(long sessionId) {
        if (active.remove(sessionId) == null) return;
        MusicVoiceBridge current = bridge;
        if (current != null) current.stop(sessionId);
    }

    /** Заранее перекодировать трек, чтобы первое включение было без задержки. */
    void prepare(String songId) {
        if (!enabled() || songId == null) return;
        synchronized (cache) {
            if (cache.containsKey(songId) || !loading.add(songId)) return;
        }
        decoder.submit(() -> {
            framesOf(songId);
            loading.remove(songId);
        });
    }

    void stopAll() {
        stopping = true;
        active.clear();
        MusicVoiceBridge current = bridge;
        if (current != null) current.stopAll();
        stopping = false;
    }

    void shutdown() {
        stopAll();
        decoder.shutdownNow();
        MusicVoiceBridge current = bridge;
        if (current != null) {
            try {
                current.close();
            } catch (RuntimeException | LinkageError ignored) {
                // закрываемся при выключении сервера
            }
        }
        bridge = null;
    }

    private List<byte[]> framesOf(String songId) {
        return framesOf(songId, 0);
    }

    private synchronized List<byte[]> framesOf(String songId, int level) {
        String key = level == 0 ? songId : songId + ".wear" + level;
        List<byte[]> ready;
        synchronized (cache) { ready = cache.get(key); }
        if (ready != null) return ready;
        MusicSongs.Song song = songs.byId(songId);
        if (song == null || !song.fileExists()) return null;
        Path target = pack.voiceDir().resolve(key + ".opus");
        Path work = plugin.getDataFolder().toPath().resolve("music").resolve("tmp");
        Path opus = MusicOpus.ensure(pack, song.file(), target, work, level);
        if (opus == null) return null;
        try {
            List<byte[]> frames = MusicOpus.frames(opus);
            if (frames.isEmpty()) return null;
            synchronized (cache) {
                cache.put(key, frames);
            }
            return frames;
        } catch (Exception error) {
            plugin.getLogger().log(Level.WARNING, "Музыка: не разобрал " + opus, error);
            return null;
        }
    }
}
