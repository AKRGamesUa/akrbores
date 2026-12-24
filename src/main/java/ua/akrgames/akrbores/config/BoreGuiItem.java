package ua.akrgames.akrbores.config;

import org.bukkit.Material;
import java.util.List;

public class BoreGuiItem {
    private final Material material;
    private final String displayName;
    private final List<String> lore;
    private final String action;

    public BoreGuiItem(Material material, String displayName, List<String> lore, String action) {
        this.material = material;
        this.displayName = displayName;
        this.lore = List.copyOf(lore);
        this.action = action;
    }

    public Material getMaterial() { return material; }
    public String getDisplayName() { return displayName; }
    public List<String> getLore() { return lore; }
    public String getAction() { return action; }
}
