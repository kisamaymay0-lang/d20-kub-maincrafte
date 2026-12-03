package com.yourserver.adaptation;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.JukeboxPlayable;
import net.kyori.adventure.text.Component;
import org.bukkit.JukeboxSong;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.inventory.ItemStack;

/**
 * Читает настоящую песню предмета, а не неполный список Material/длительностей.
 *
 * <p>Песня бывает двух видов: ванильная (её звук и длительность записаны в ресурсах
 * игры) и своя ({@link CustomDisc}) — у неё звук лежит в нашем паке, и вместо
 * {@link Sound} известен только ключ события. Поэтому в {@link Track} есть и то,
 * и другое: {@code sound} для ванили, {@code eventKey} для своей музыки.
 */
final class DiscTracks {

    /**
     * Песня: ключ, звук (для своей музыки — {@code null}), ключ события для
     * строкового воспроизведения и длительность в тиках.
     */
    record Track(NamespacedKey key, Sound sound, String eventKey, long durationTicks) {

        /** Своя музыка: звук просится строкой, ванильного {@link Sound} у неё нет. */
        boolean custom() {
            return sound == null && eventKey != null;
        }
    }

    private DiscTracks() {
    }

    private static JukeboxSong song(ItemStack item) {
        if (item == null || item.getType() == Material.AIR || item.getAmount() <= 0) {
            return null;
        }
        // getData включает ванильные компоненты по умолчанию, в отличие
        // от проверки только явно записанного ItemMeta. Учитывает и замену
        // песни датапаком, и явное удаление jukebox_playable у предмета.
        JukeboxPlayable playable = item.getData(DataComponentTypes.JUKEBOX_PLAYABLE);
        return playable == null ? null : playable.jukeboxSong();
    }

    static NamespacedKey songKey(ItemStack item) {
        if (CustomDisc.is(item)) {
            return NamespacedKey.fromString(CustomDisc.eventKey(CustomDisc.id(item)));
        }
        JukeboxSong song = song(item);
        return song == null ? null : song.getKey();
    }

    /** Песня предмета: своя музыка — из данных предмета, иначе ванильная. */
    static Track resolve(ItemStack item) {
        if (CustomDisc.is(item)) {
            return customTrack(item);
        }
        JukeboxSong song = song(item);
        if (song == null) {
            return null;
        }
        long ticks = durationTicks(song.getLengthInSeconds());
        return ticks > 0 ? new Track(song.getKey(), song.getSound(), null, ticks) : null;
    }

    /** Своя пластинка: звук по ключу события, длительность записана в предмете. */
    private static Track customTrack(ItemStack item) {
        String id = CustomDisc.id(item);
        long ticks = CustomDisc.ticks(item);
        if (id == null || ticks <= 0) {
            return null;
        }
        String eventKey = CustomDisc.eventKey(id);
        return new Track(NamespacedKey.fromString(eventKey), null, eventKey, ticks);
    }

    /** Песня пластинки по её материалу: сама пластинка «из ничего», без инвентаря. */
    static Track trackOf(Material material) {
        return material == null || material == Material.AIR ? null : resolve(new ItemStack(material));
    }

    /**
     * Название песни для описания кассеты. Берётся из описания самой песни, а не из
     * названия предмета: у пластинки предмет называется «Пластинка», а песня —
     * «C418 - cat». Строка остаётся переводимой, поэтому клиент покажет свой язык.
     */
    static Component title(Material material) {
        if (material == null || material == Material.AIR) return Component.empty();
        JukeboxSong song = song(new ItemStack(material));
        if (song == null) return Component.text(material.name());
        Component description = song.getDescription();
        return description == null ? Component.text(material.name()) : description;
    }

    // ===== ТОКЕНЫ ПЕСЕН В КАССЕТЕ =====

    /**
     * Токен песни для кассеты: имя материала ванильной пластинки или
     * {@code #<номер>} для своей музыки. {@code null} — это не пластинка.
     */
    static String tokenOf(ItemStack item) {
        if (CustomDisc.is(item)) {
            return CustomDisc.token(CustomDisc.id(item));
        }
        return songKey(item) == null ? null : item.getType().name();
    }

    /** Токен → песня; своя музыка ищется в каталоге {@link MusicSongs}. */
    static Track resolveToken(String token) {
        if (token == null || token.isBlank()) return null;
        if (token.startsWith(CustomDisc.TOKEN_PREFIX)) {
            MusicSongs songs = MusicSongs.instance();
            MusicSongs.Song song = songs == null ? null : songs.byId(token.substring(1));
            if (song == null) return null;
            long ticks = song.ticks();
            return ticks > 0 ? new Track(NamespacedKey.fromString(song.eventKey()), null, song.eventKey(), ticks) : null;
        }
        Material material = materialOrNull(token);
        return material == null ? null : trackOf(material);
    }

    /** Токен → название строки в описании кассеты. */
    static Component titleOfToken(String token) {
        if (token == null || token.isBlank()) return Component.text("?");
        if (token.startsWith(CustomDisc.TOKEN_PREFIX)) {
            MusicSongs songs = MusicSongs.instance();
            MusicSongs.Song song = songs == null ? null : songs.byId(token.substring(1));
            return song == null
                    ? Component.text("Песня удалена")
                    : song.titleComponent();
        }
        Material material = materialOrNull(token);
        return material == null ? Component.text(token) : title(material);
    }

    /** Материал по имени, {@code null} если такого нет (без исключений). */
    static Material materialOrNull(String name) {
        if (name == null || name.isBlank()) return null;
        try {
            Material material = Material.valueOf(name);
            return material == Material.AIR ? null : material;
        } catch (IllegalArgumentException error) {
            return null;
        }
    }

    /** Токен вообще может звучать: есть и пластинка, и песня. */
    static boolean playableToken(String token) {
        return token != null && !token.isBlank() && resolveToken(token) != null;
    }

    static long durationTicks(float seconds) {
        if (!Float.isFinite(seconds) || seconds <= 0f) {
            return 0L;
        }
        // Округляем вверх: дробная длительность не должна обрезать конец песни.
        return Math.max(1L, (long) Math.ceil(seconds * 20.0D));
    }
}
