package com.yourserver.adaptation;

import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

/**
 * ПКМ записанной кассетой в руке: список песен идёт по порядку — звучащей становится
 * следующая, прежняя уходит серой строкой. Звук при этом не играет: кассета звучит
 * только в медном нотном блоке.
 */
final class CassetteListener implements Listener {

    private final CassetteCatalog catalog;

    CassetteListener(CassetteCatalog catalog) {
        this.catalog = catalog;
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        if (event.getAction() != Action.RIGHT_CLICK_AIR) return;

        ItemStack item = event.getItem();
        if (!Cassette.isRecorded(item)) return;

        ItemStack next = Cassette.advance(item);
        if (next.getAmount() > 1) {
            // Стопка кассет: переключаем только ту, что в руке, остальные не трогаем.
            ItemStack single = next.clone();
            single.setAmount(1);
            next.setAmount(next.getAmount() - 1);
            event.getPlayer().getInventory().setItemInMainHand(next);
            var left = event.getPlayer().getInventory().addItem(single);
            for (ItemStack dropped : left.values()) {
                event.getPlayer().getWorld().dropItem(event.getPlayer().getLocation(), dropped);
            }
        } else {
            event.getPlayer().getInventory().setItemInMainHand(next);
        }

        if (catalog != null) {
            catalog.setPlaying(Cassette.id(next), Cassette.tracks(next), Cassette.index(next));
        }
    }
}
