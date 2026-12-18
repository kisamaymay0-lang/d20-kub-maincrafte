package com.yourserver.adaptation;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

/**
 * Пластинка с собственной музыкой.
 *
 * <p>Обычная пластинка играет то, что записано в ресурсах игры. Своя музыка так не
 * работает: звук появляется только в ресурспаке. Поэтому такая пластинка хранит
 * в самом предмете три вещи — номер трека, название для описания и длительность, —
 * а звук лежит в паке как {@code f8music:music.<номер>}.
 *
 * <p>В описании кассеты такая песня записывается токеном {@code #<номер>}: иначе
 * пришлось бы держать в кассете весь трек.
 */
final class CustomDisc {

    /** Префикс токена своей песни: {@code #lava}. */
    static final String TOKEN_PREFIX = "#";

    private static final NamespacedKey ID_KEY = new NamespacedKey("f8resurs", "music_id");
    private static final NamespacedKey TITLE_KEY = new NamespacedKey("f8resurs", "music_title");
    private static final NamespacedKey TICKS_KEY = new NamespacedKey("f8resurs", "music_ticks");

    private CustomDisc() {
    }

    /** Ключ звука в паке: {@code f8music:music.<номер>}. */
    static String eventKey(String id) {
        return "f8music:music." + id;
    }

    /** Токен песни в описании кассеты. */
    static String token(String id) {
        return TOKEN_PREFIX + id;
    }

    /** Переписать пластинку под свою музыку: название, блеск и данные трека. */
    static ItemStack write(ItemStack disc, String id, String title, long ticks) {
        ItemStack result = disc.clone();
        result.setAmount(1);
        ItemMeta meta = result.getItemMeta();
        if (meta == null) return disc;
        meta.getPersistentDataContainer().set(ID_KEY, PersistentDataType.STRING, id);
        meta.getPersistentDataContainer().set(TITLE_KEY, PersistentDataType.STRING, title);
        meta.getPersistentDataContainer().set(TICKS_KEY, PersistentDataType.LONG, ticks);
        meta.itemName(Component.text(title, NamedTextColor.WHITE).decoration(TextDecoration.ITALIC, false));
        meta.setEnchantmentGlintOverride(true);
        result.setItemMeta(meta);
        return result;
    }

    static boolean is(ItemStack item) {
        if (item == null || item.getType() == Material.AIR) return false;
        ItemMeta meta = item.getItemMeta();
        return meta != null
                && meta.getPersistentDataContainer().has(ID_KEY, PersistentDataType.STRING);
    }

    static String id(ItemStack item) {
        if (!is(item)) return null;
        return item.getItemMeta().getPersistentDataContainer().get(ID_KEY, PersistentDataType.STRING);
    }

    static String title(ItemStack item) {
        if (!is(item)) return null;
        return item.getItemMeta().getPersistentDataContainer().get(TITLE_KEY, PersistentDataType.STRING);
    }

    /** Длительность в тиках; 0 — неизвестно. */
    static long ticks(ItemStack item) {
        if (!is(item)) return 0L;
        Long stored = item.getItemMeta().getPersistentDataContainer().get(TICKS_KEY, PersistentDataType.LONG);
        return stored == null ? 0L : Math.max(0L, stored);
    }

    /** Сколько тиков занимает трек известной длительности в секундах. */
    static long ticks(double seconds) {
        if (!Double.isFinite(seconds) || seconds <= 0) return 0L;
        return Math.max(1L, (long) Math.ceil(seconds * 20.0D));
    }
}
