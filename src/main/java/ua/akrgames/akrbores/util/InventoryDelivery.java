package ua.akrgames.akrbores.util;

import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import java.util.Map;

public final class InventoryDelivery {
    private InventoryDelivery() {
    }

    public static boolean giveOrDrop(Player player, ItemStack item) {
        Map<Integer, ItemStack> leftovers = player.getInventory().addItem(item);
        for (ItemStack remainder : leftovers.values()) {
            player.getWorld().dropItemNaturally(player.getLocation(), remainder);
        }
        return !leftovers.isEmpty();
    }
}
