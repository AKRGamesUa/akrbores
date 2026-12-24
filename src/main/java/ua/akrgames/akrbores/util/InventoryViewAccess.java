package ua.akrgames.akrbores.util;

import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryView;
import java.lang.reflect.Method;

public final class InventoryViewAccess {
    private static final Method TOP_INVENTORY = findTopInventory();

    private InventoryViewAccess() { }

    private static Method findTopInventory() {
        try {
            return InventoryView.class.getMethod("getTopInventory");
        } catch (NoSuchMethodException exception) {
            throw new IllegalStateException("InventoryView.getTopInventory is unavailable", exception);
        }
    }

    public static Inventory getTopInventory(Player player) {
        try {
            return (Inventory) TOP_INVENTORY.invoke(player.getOpenInventory());
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Could not read the player's open inventory", exception);
        }
    }
}
