package com.yourserver.adaptation;

import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * ПКМ записанной кассетой в руке: рука делает замах, а звучащей становится следующая
 * песня. Шифт + ПКМ — то же самое, но в обратном порядке.
 *
 * <p>Список песен в описании при этом не переставляется: строки всегда идут в порядке
 * записи, переезжает только отметка «▶».
 *
 * <p>Звук при переключении не играет: кассета звучит только в медном нотном блоке.
 */
final class CassetteListener implements Listener {

    /**
     * Кулдаун прокрутки. Невидимый и короткий: без него одно зажатие ПКМ
     * пролистывает сразу несколько песен (клиент шлёт ПКМ пачкой).
     */
    private static final long SCROLL_COOLDOWN_MS = 350L;

    private final CassetteCatalog catalog;
    private final Map<UUID, Long> lastScroll = new HashMap<>();

    CassetteListener(CassetteCatalog catalog) {
        this.catalog = catalog;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEvent event) {
        Action action = event.getAction();
        if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        EquipmentSlot hand = event.getHand();
        if (hand == null) {
            return;
        }

        // У медного блока и АПВШ на ПКМ своё меню — их не перебиваем, иначе
        // кассету нельзя будет положить в слот таймера.
        Block clicked = event.getClickedBlock();
        if (clicked != null && opensItsOwnMenu(clicked)) {
            return;
        }

        Player player = event.getPlayer();
        PlayerInventory inventory = player.getInventory();
        ItemStack mainHand = inventory.getItemInMainHand();
        ItemStack target = hand == EquipmentSlot.HAND ? mainHand : inventory.getItemInOffHand();
        if (!Cassette.isRecorded(target)) {
            return;
        }
        // Обе руки с кассетами: событие приходит на каждую — считаем один раз, по главной.
        if (hand != EquipmentSlot.HAND && Cassette.isRecorded(mainHand)) {
            return;
        }

        long now = System.currentTimeMillis();
        Long last = lastScroll.get(player.getUniqueId());
        if (last != null && now - last < SCROLL_COOLDOWN_MS) {
            return;
        }
        lastScroll.put(player.getUniqueId(), now);

        ItemStack changed = player.isSneaking()
                ? Cassette.previous(target)
                : Cassette.advance(target);

        if (hand == EquipmentSlot.HAND) {
            inventory.setItemInMainHand(changed);
            player.swingMainHand();
        } else {
            inventory.setItemInOffHand(changed);
            player.swingOffHand();
        }

        if (catalog != null) {
            catalog.setPlaying(Cassette.id(changed), Cassette.tracks(changed), Cassette.index(changed));
        }
    }

    /** Блоки, которые сами обрабатывают ПКМ: сундуки, двери, кнопки, наши блоки. */
    private static boolean opensItsOwnMenu(Block block) {
        if (CraftEngineCopper.isCopper(block)) {
            return true;
        }
        if (CraftEngineApvsh.isApvsh(block)) {
            return true;
        }
        return block.getType().isInteractable();
    }
}
