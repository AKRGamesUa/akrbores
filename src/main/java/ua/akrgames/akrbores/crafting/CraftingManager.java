package ua.akrgames.akrbores.crafting;

import org.bukkit.Keyed;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import ua.akrgames.akrbores.bore.BoreManager;
import ua.akrgames.akrbores.config.BoreConfig;
import ua.akrgames.akrbores.config.ConfigManager;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public final class CraftingManager implements Listener {
    private final JavaPlugin plugin;
    private final BoreManager boreManager;
    private final ConfigManager configManager;
    private final Set<NamespacedKey> registeredRecipes = new HashSet<>();
    private final List<String> errors = new ArrayList<>();
    private final List<String> warnings = new ArrayList<>();
    private final Set<BukkitTask> discoveryTasks = new HashSet<>();
    private final RecipeBookSync recipeBookSync;

    public CraftingManager(JavaPlugin plugin, BoreManager boreManager, ConfigManager configManager) {
        this.plugin = plugin;
        this.boreManager = boreManager;
        this.configManager = configManager;
        this.recipeBookSync = new RecipeBookSync(plugin);
    }

    public void reload() {
        Set<NamespacedKey> previousRecipes = new HashSet<>(registeredRecipes);
        unregisterRecipes();
        errors.clear();
        warnings.clear();
        ConfigurationSection bores = plugin.getConfig().getConfigurationSection("bores");
        if (bores == null) {
            finishReload(previousRecipes);
            return;
        }
        for (String id : bores.getKeys(false)) {
            ConfigurationSection section = bores.getConfigurationSection(id + ".crafting");
            if (section == null || !section.getBoolean("enabled", false)) continue;
            try {
                BoreConfig bore = configManager.getBoreConfig(id);
                if (bore == null) throw new IllegalArgumentException("bore configuration was rejected");
                RecipeDefinition definition = RecipeDefinition.read(section);
                ItemStack result = boreManager.createBoreHead(bore);
                if (result == null) throw new IllegalArgumentException("could not create bore item");
                NamespacedKey key = new NamespacedKey(plugin, "bore_craft_" + UUID.nameUUIDFromBytes(id.getBytes(StandardCharsets.UTF_8)));
                ShapedRecipe recipe = new ShapedRecipe(key, result);
                recipe.shape(definition.shape().toArray(new String[0]));
                definition.ingredients().forEach(recipe::setIngredient);
                if (!definition.category().apply(recipe)) {
                    String warning = "bores." + id + ".crafting.category=" + definition.category()
                            + ": category selection is unsupported on this server; using the game's default category";
                    warnings.add(warning);
                    plugin.getLogger().warning(warning);
                }
                if (!plugin.getServer().addRecipe(recipe)) throw new IllegalArgumentException("recipe registration rejected: " + key);
                registeredRecipes.add(key);
            } catch (IllegalArgumentException exception) {
                String message = "bores." + id + ".crafting: " + exception.getMessage();
                errors.add(message);
                plugin.getLogger().warning(message);
            }
        }
        finishReload(previousRecipes);
    }

    private void finishReload(Set<NamespacedKey> previousRecipes) {
        previousRecipes.removeAll(registeredRecipes);
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            if (!previousRecipes.isEmpty()) player.undiscoverRecipes(previousRecipes);
        }
        recipeBookSync.sync();
        for (Player player : plugin.getServer().getOnlinePlayers()) discover(player);
    }

    private void discover(Player player) {
        Set<NamespacedKey> missingRecipes = new HashSet<>(registeredRecipes);
        missingRecipes.removeAll(player.getDiscoveredRecipes());
        if (!missingRecipes.isEmpty()) player.discoverRecipes(missingRecipes);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        UUID playerId = event.getPlayer().getUniqueId();
        BukkitTask[] pending = new BukkitTask[1];
        pending[0] = plugin.getServer().getScheduler().runTask(plugin, () -> {
            discoveryTasks.remove(pending[0]);
            Player player = plugin.getServer().getPlayer(playerId);
            if (player == null || !player.isOnline() || registeredRecipes.isEmpty()) return;
            discover(player);
        });
        discoveryTasks.add(pending[0]);
    }

    private NamespacedKey ownedKey(Recipe recipe) {
        if (!(recipe instanceof Keyed keyed)) return null;
        NamespacedKey key = keyed.getKey();
        return key.getNamespace().equals(plugin.getName().toLowerCase(java.util.Locale.ROOT))
                && key.getKey().startsWith("bore_craft_") ? key : null;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPrepare(PrepareItemCraftEvent event) {
        NamespacedKey key = ownedKey(event.getRecipe());
        if (key == null) return;
        if (!registeredRecipes.contains(key)) event.getInventory().setResult(null);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCraft(CraftItemEvent event) {
        NamespacedKey key = ownedKey(event.getRecipe());
        if (key == null) return;
        if (!registeredRecipes.contains(key)) {
            event.setCancelled(true);
            event.getInventory().setResult(null);
        }
    }

    public void cleanup() {
        boolean hadRecipes = !registeredRecipes.isEmpty();
        unregisterRecipes();
        if (hadRecipes) recipeBookSync.sync();
    }

    private void unregisterRecipes() {
        for (BukkitTask task : discoveryTasks) task.cancel();
        discoveryTasks.clear();
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            if (ua.akrgames.akrbores.util.InventoryViewAccess.getTopInventory(player) instanceof org.bukkit.inventory.CraftingInventory inventory
                    && ownedKey(inventory.getRecipe()) != null) player.closeInventory();
        }
        for (NamespacedKey key : registeredRecipes) plugin.getServer().removeRecipe(key);
        registeredRecipes.clear();
    }

    public String debugStatus() {
        StringBuilder report = new StringBuilder("[INFO] crafting recipes=" + registeredRecipes.size() + "\n");
        for (String error : errors) report.append("[ERROR] ").append(error).append('\n');
        report.append("[INFO] crafting category-api=").append(RecipeCategory.isSupported()).append('\n');
        report.append(recipeBookSync.debugStatus()).append('\n');
        for (String warning : warnings) report.append("[WARN] ").append(warning).append('\n');
        return report.toString();
    }
}
