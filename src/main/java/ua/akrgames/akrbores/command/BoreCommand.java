package ua.akrgames.akrbores.command;

import ua.akrgames.akrbores.bore.BoreManager;
import ua.akrgames.akrbores.config.BoreConfig;
import ua.akrgames.akrbores.config.ConfigManager;
import ua.akrgames.akrbores.update.PluginUpdater;
import ua.akrgames.akrbores.progress.ProgressManager;
import ua.akrgames.akrbores.util.InventoryDelivery;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.UUID;

public class BoreCommand implements CommandExecutor {

    private final JavaPlugin plugin;
    private final ConfigManager configManager;
    private final BoreManager boreManager;
    private final PluginUpdater pluginUpdater;
    private final ProgressManager progressManager;

    public BoreCommand(JavaPlugin plugin, ConfigManager configManager, BoreManager boreManager, PluginUpdater pluginUpdater, ProgressManager progressManager) {
        this.plugin = plugin;
        this.configManager = configManager;
        this.boreManager = boreManager;
        this.pluginUpdater = pluginUpdater;
        this.progressManager = progressManager;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            if (!sender.hasPermission("akrbores.command")) {
                sender.sendMessage(configManager.getMessage("no-permission"));
                return true;
            }
            sender.sendMessage(configManager.getMessage("command-usage"));
            return true;
        }

        String subCommand = args[0].toLowerCase(java.util.Locale.ROOT);

        // ──────────────────────────────
        // Command: /abores help
        // ──────────────────────────────
        if (subCommand.equals("help")) {
            if (!sender.hasPermission("akrbores.help")) {
                sender.sendMessage(configManager.getMessage("help-no-permission"));
                return true;
            }

            sender.sendMessage(configManager.getMessage("help-header"));
            sender.sendMessage(" "); // порожній рядок для краси

            // Виводимо тільки ті команди, на які є права
            sendHelpLine(sender, "give",   "help-give",   "akrbores.give");
            sendHelpLine(sender, "cancel", "help-cancel", "akrbores.cancel");
            sendHelpLine(sender, "set",    "help-set",    "akrbores.set");
            sendHelpLine(sender, "reload", "help-reload", "akrbores.reload");
            sendHelpLine(sender, "list",   "help-list",   "akrbores.list");
            sendHelpLine(sender, "update", "help-update", "akrbores.update");
            sendHelpLine(sender, "downgrade", "help-downgrade", "akrbores.update");
            sendHelpLine(sender, "help",   "help-help",   "akrbores.help");
            sendHelpLine(sender, "progress", "help-progress", "akrbores.progressbar");
            sendHelpLine(sender, "pause", "help-pause", "akrbores.pause");

            return true;
        }

        // ──────────────────────────────
        // other commands
        // ──────────────────────────────
        switch (subCommand) {
            case "pause":
                if (!sender.hasPermission("akrbores.pause")) {
                    sender.sendMessage(configManager.getMessage("no-permission"));
                } else if (args.length != 2) {
                    sender.sendMessage(configManager.getMessage("pause-usage"));
                } else {
                    boreManager.changePause(sender, args[1]);
                }
                return true;
            case "progress":
                if (!sender.hasPermission("akrbores.progressbar")) {
                    sender.sendMessage(configManager.getMessage("no-permission"));
                    return true;
                }
                if (!(sender instanceof Player)) {
                    sender.sendMessage(configManager.getMessage("command-player-only"));
                    return true;
                }
                if (args.length != 1) {
                    sender.sendMessage(configManager.getMessage("progress-usage"));
                    return true;
                }
                progressManager.toggle((Player) sender);
                return true;
            case "update":
                if (!sender.hasPermission("akrbores.update")) {
                    sender.sendMessage(configManager.getMessage("no-permission"));
                    return true;
                }
                if (args.length != 1) {
                    sender.sendMessage(configManager.getMessage("update-usage"));
                    return true;
                }
                pluginUpdater.updateToLatest(sender);
                return true;

            case "downgrade":
                if (!sender.hasPermission("akrbores.update")) {
                    sender.sendMessage(configManager.getMessage("no-permission"));
                    return true;
                }
                if (args.length == 1) {
                    if (!pluginUpdater.isVersionsLoaded()) {
                        sender.sendMessage(configManager.getMessage("update-versions-loading"));
                        pluginUpdater.refreshVersions();
                        return true;
                    }
                    String olderVersions = String.join(", ", pluginUpdater.getAvailableDowngradeVersions());
                    sender.sendMessage(configManager.getMessage("downgrade-versions-list", "%versions%",
                            olderVersions.isEmpty() ? "—" : olderVersions));
                    return true;
                }
                if (args.length != 2) {
                    sender.sendMessage(configManager.getMessage("downgrade-usage"));
                    return true;
                }
                if (!pluginUpdater.isVersionsLoaded()) {
                    sender.sendMessage(configManager.getMessage("update-versions-loading"));
                    pluginUpdater.refreshVersions();
                    return true;
                }
                pluginUpdater.downgradeToVersion(args[1], sender);
                return true;

            case "give":
                if (!sender.hasPermission("akrbores.give")) {
                    sender.sendMessage(configManager.getMessage("no-permission"));
                    return true;
                }
                if (args.length != 4) {
                    sender.sendMessage(configManager.getMessage("give-usage"));
                    return true;
                }

                String boreId = args[1];
                String targetPlayerName = args[2];
                String countStr = args[3];

                Player targetPlayer = Bukkit.getPlayer(targetPlayerName);
                if (targetPlayer == null || !targetPlayer.isOnline()) {
                    sender.sendMessage(configManager.getMessage("give-player-not-found", "%player%", targetPlayerName));
                    return true;
                }

                int count;
                try {
                    count = Integer.parseInt(countStr);
                    if (count <= 0) {
                        sender.sendMessage(configManager.getMessage("give-invalid-count"));
                        return true;
                    }
                } catch (NumberFormatException e) {
                    sender.sendMessage(configManager.getMessage("give-invalid-count"));
                    return true;
                }

                BoreConfig boreConfig = configManager.getBoreConfig(boreId);
                if (boreConfig == null) {
                    sender.sendMessage(configManager.getMessage("give-bore-not-found", "%bore_id%", boreId));
                    return true;
                }

                ItemStack boreHead = boreManager.createBoreHead(boreConfig);
                if (boreHead == null) {
                    sender.sendMessage(configManager.getMessage("give-failed-create-head"));
                    return true;
                }

                boreHead.setAmount(count);
                if (InventoryDelivery.giveOrDrop(targetPlayer, boreHead)) {
                    sender.sendMessage(configManager.getMessage("give-inventory-full", "%player%", targetPlayerName));
                    if (sender != targetPlayer) {
                        targetPlayer.sendMessage(configManager.getMessage("give-inventory-full"));
                    }
                } else {
                    sender.sendMessage(configManager.getMessage("give-success", "%bore_id%", boreId, "%player%", targetPlayerName, "%count%", String.valueOf(count)));
                    if (sender != targetPlayer) {
                        targetPlayer.sendMessage(configManager.getMessage("give-success-received", "%bore_id%", boreId, "%count%", String.valueOf(count)));
                    }
                }
                return true;

            case "cancel":
                if (!(sender instanceof Player)) {
                    sender.sendMessage(configManager.getMessage("command-player-only"));
                    return true;
                }
                Player player = (Player) sender;
                if (!player.hasPermission("akrbores.cancel")) {
                    player.sendMessage(configManager.getMessage("no-permission"));
                    return true;
                }
                if (args.length != 2) {
                    player.sendMessage(configManager.getMessage("cancel-usage"));
                    return true;
                }

                String uniqueBoreId = args[1];
                if (uniqueBoreId.equalsIgnoreCase("all")) {
                    int canceledCount = 0;
                    for (Location loc : new java.util.ArrayList<>(boreManager.boreLocations.keySet())) {
                        if (player.hasPermission("akrbores.cancel.others") || boreManager.isBoreOwner(loc, player.getUniqueId())) {
                            boreManager.cancelBore(loc, player);
                            canceledCount++;
                        }
                    }
                    if (canceledCount > 0) {
                        player.sendMessage(configManager.getMessage("cancel-all-success", "%count%", String.valueOf(canceledCount)));
                    } else {
                        player.sendMessage(configManager.getMessage("cancel-all-none"));
                    }
                    return true;
                }

                Location boreLoc = boreManager.getBoreLocationByUniqueId(uniqueBoreId);
                if (boreLoc == null) {
                    player.sendMessage(configManager.getMessage("cancel-bore-not-found", "%unique_id%", uniqueBoreId));
                    return true;
                }

                if (!player.hasPermission("akrbores.cancel.others") && !boreManager.isBoreOwner(boreLoc, player.getUniqueId())) {
                    player.sendMessage(configManager.getMessage("cancel-not-owner"));
                    return true;
                }

                boreManager.cancelBore(boreLoc, player);
                player.sendMessage(configManager.getMessage("cancel-success", "%unique_id%", uniqueBoreId));
                return true;

            case "reload":
                if (!sender.hasPermission("akrbores.reload")) {
                    sender.sendMessage(configManager.getMessage("no-permission"));
                    return true;
                }
                if (args.length != 1) {
                    sender.sendMessage(configManager.getMessage("reload-usage"));
                    return true;
                }

                try {
                    configManager.reloadConfig();
                    boreManager.getLagProtection().reload();
                    boreManager.getStorageManager().reload();
                    progressManager.reload();
                    if (plugin instanceof ua.akrgames.akrbores.Akrbores akrbores) {
                        akrbores.reloadCrafting();
                        akrbores.reloadDebug();
                    }
                    sender.sendMessage(configManager.getMessage("reload-success"));
                } catch (Exception e) {
                    sender.sendMessage(configManager.getMessage("reload-error", "%error%", e.getMessage()));
                }
                return true;

            case "set":
                if (!(sender instanceof Player)) {
                    sender.sendMessage(configManager.getMessage("command-player-only"));
                    return true;
                }
                player = (Player) sender;
                if (!player.hasPermission("akrbores.set")) {
                    player.sendMessage(configManager.getMessage("no-permission"));
                    return true;
                }
                if (args.length != 2) {
                    player.sendMessage(configManager.getMessage("set-usage"));
                    return true;
                }

                boreId = args[1];
                boreConfig = configManager.getBoreConfig(boreId);
                if (boreConfig == null) {
                    player.sendMessage(configManager.getMessage("set-bore-not-found", "%bore_id%", boreId));
                    return true;
                }

                boreHead = boreManager.createBoreHead(boreConfig);
                if (boreHead == null) {
                    player.sendMessage(configManager.getMessage("set-failed-create-head"));
                    return true;
                }

                boreLoc = player.getLocation().getBlock().getLocation().add(0, 1, 0);
                boreManager.startBorePlacement(player, boreId, boreHead);
                player.sendMessage(configManager.getMessage("set-success", "%bore_id%", boreId));
                return true;

            case "list":
                if (!(sender instanceof Player)) {
                    sender.sendMessage(configManager.getMessage("command-player-only"));
                    return true;
                }
                player = (Player) sender;
                if (!player.hasPermission("akrbores.list")) {
                    player.sendMessage(configManager.getMessage("no-permission"));
                    return true;
                }
                if (args.length != 1) {
                    player.sendMessage(configManager.getMessage("list-usage"));
                    return true;
                }

                int boreCount = 0;
                player.sendMessage(configManager.getMessage("list-header"));
                for (Location loc : new java.util.ArrayList<>(boreManager.boreLocations.keySet())) {
                    String uniqueId = boreManager.getBoreUniqueId(loc);
                    BoreConfig config = boreManager.getBoreConfigByLocation(loc);
                    boreId = config != null ? config.getId() : "Unknown";
                    UUID ownerId = boreManager.boreLocations.get(loc);
                    String ownerName = plugin.getServer().getOfflinePlayer(ownerId).getName();
                    if (ownerName == null) {
                        ownerName = "Невідомий";
                    }
                    String worldName = loc.getWorld().getName();
                    player.sendMessage(configManager.getMessage("list-entry",
                            "%unique_id%", uniqueId,
                            "%bore_id%", boreId,
                            "%x%", String.valueOf(loc.getBlockX()),
                            "%y%", String.valueOf(loc.getBlockY()),
                            "%z%", String.valueOf(loc.getBlockZ()),
                            "%owner%", ownerName,
                            "%world%", worldName));
                    boreCount++;
                }
                if (boreCount == 0) {
                    player.sendMessage(configManager.getMessage("list-none"));
                } else {
                    player.sendMessage(configManager.getMessage("list-footer", "%count%", String.valueOf(boreCount)));
                }
                return true;

            default:
                if (!sender.hasPermission("akrbores.command")) {
                    sender.sendMessage(configManager.getMessage("no-permission"));
                    return true;
                }
                sender.sendMessage(configManager.getMessage("invalid-subcommand", "%subcommand%", args[0]));
                sender.sendMessage(configManager.getMessage("command-usage"));
                return true;
        }
    }

    // ──────────────────────────────
    // Helper method for displaying help lines
    // ──────────────────────────────
    private void sendHelpLine(CommandSender sender, String commandName, String descriptionKey, String permission) {
        if (sender.hasPermission(permission) || sender.hasPermission("akrbores.admin")) {
            String description = configManager.getMessage(descriptionKey);
            String line = configManager.getMessage("help-command-line",
                    "%command%", commandName,
                    "%description%", description);
            sender.sendMessage(line);
        }
    }
}
