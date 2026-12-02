package com.yourserver.adaptation;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.JukeboxPlayable;
import net.kyori.adventure.text.Component;
import org.bukkit.JukeboxSong;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.inventory.ItemStack;

/** Читает настоящую песню предмета, а не неполный список Material/длительностей. */
final class DiscTracks {

    record Track(NamespacedKey key, Sound sound, long durationTicks) {
    }

    private DiscTracks() {
    }

    private static JukeboxSong song(ItemStack item) {
        if (item == null || item.getType().isAir() || item.getAmount() <= 0) {
            return null;
        }
        // getData включает ванильные компоненты по умолчанию, в отличие
        // от проверки только явно записанного ItemMeta. Учитывает и замену
        // песни датапаком, и явное удаление jukebox_playable у предмета.
        JukeboxPlayable playable = item.getData(DataComponentTypes.JUKEBOX_PLAYABLE);
        return playable == null ? null : playable.jukeboxSong();
    }

    static NamespacedKey songKey(ItemStack item) {
        JukeboxSong song = song(item);
        return song == null ? null : song.getKey();
    }

    static Track resolve(ItemStack item) {
        JukeboxSong song = song(item);
        if (song == null) {
            return null;
        }
        long ticks = durationTicks(song.getLengthInSeconds());
        return ticks > 0 ? new Track(song.getKey(), song.getSound(), ticks) : null;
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

    static long durationTicks(float seconds) {
        if (!Float.isFinite(seconds) || seconds <= 0f) {
            return 0L;
        }
        // Округляем вверх: дробная длительность не должна обрезать конец песни.
        return Math.max(1L, (long) Math.ceil(seconds * 20.0D));
    }
}
