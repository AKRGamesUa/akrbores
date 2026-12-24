package ua.akrgames.akrbores.command;

import ua.akrgames.akrbores.bore.BoreManager;
import ua.akrgames.akrbores.config.ConfigManager;
import ua.akrgames.akrbores.update.PluginUpdater;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

public class BoreTabCompleter implements TabCompleter {

    private final ConfigManager configManager;
    private final BoreManager boreManager;
    private final PluginUpdater pluginUpdater;

    public BoreTabCompleter(ConfigManager configManager, BoreManager boreManager, PluginUpdater pluginUpdater) {
        this.configManager = configManager;
        this.boreManager = boreManager;
        this.pluginUpdater = pluginUpdater;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> completions = new ArrayList<>();

        if (args.length == 1) {
            List<String> subcommands = new ArrayList<>();
            if (sender.hasPermission("akrbores.pause")) subcommands.add("pause");
            if (sender instanceof Player && sender.hasPermission("akrbores.progressbar")) {
                subcommands.add("progress");
            }
            if (sender.hasPermission("akrbores.give")) {
                subcommands.add("give");
            }
            if (sender.hasPermission("akrbores.cancel") && sender instanceof Player) {
                subcommands.add("cancel");
            }
            if (sender.hasPermission("akrbores.reload")) {
                subcommands.add("reload");
            }
            if (sender.hasPermission("akrbores.set") && sender instanceof Player) {
                subcommands.add("set");
            }
            if (sender.hasPermission("akrbores.list") && sender instanceof Player) {
                subcommands.add("list");
            }
            // Додаємо "help" сюди (з перевіркою прав)
            if (sender.hasPermission("akrbores.help")) {
                subcommands.add("help");
            }
            if (sender.hasPermission("akrbores.update")) {
                subcommands.add("update");
                subcommands.add("downgrade");
            }
            return subcommands.stream()
                    .filter(s -> s.toLowerCase().startsWith(args[0].toLowerCase()))
                    .collect(Collectors.toList());
        }

        if (args.length == 2 && args[0].equalsIgnoreCase("downgrade") && sender.hasPermission("akrbores.update")) {
            return pluginUpdater.getAvailableDowngradeVersions().stream()
                    .filter(version -> version.toLowerCase().startsWith(args[1].toLowerCase()))
                    .collect(Collectors.toList());
        }

        if (args.length == 2 && args[0].equalsIgnoreCase("pause") && sender.hasPermission("akrbores.pause")) {
            List<String> targets = new ArrayList<>();
            targets.add("all");
            for (Location location : boreManager.boreLocations.keySet()) {
                if (boreManager.canPause(location) && boreManager.canManagePause(sender, location)) {
                    String id = boreManager.getBoreUniqueId(location);
                    if (id != null) targets.add(id);
                }
            }
            return targets.stream().filter(target -> target.toLowerCase(java.util.Locale.ROOT)
                    .startsWith(args[1].toLowerCase(java.util.Locale.ROOT))).collect(Collectors.toList());
        }

        if (args.length == 2 && args[0].equalsIgnoreCase("give") && sender.hasPermission("akrbores.give")) {
            return configManager.getBoreConfigs().keySet().stream()
                    .filter(s -> s.toLowerCase().startsWith(args[1].toLowerCase()))
                    .collect(Collectors.toList());
        }

        if (args.length == 3 && args[0].equalsIgnoreCase("give") && sender.hasPermission("akrbores.give")) {
            return Bukkit.getOnlinePlayers().stream()
                    .map(Player::getName)
                    .filter(name -> name.toLowerCase().startsWith(args[2].toLowerCase()))
                    .collect(Collectors.toList());
        }

        if (args.length == 4 && args[0].equalsIgnoreCase("give") && sender.hasPermission("akrbores.give")) {
            return Arrays.asList("1", "5", "10", "32", "64").stream()
                    .filter(s -> s.startsWith(args[3]))
                    .collect(Collectors.toList());
        }

        if (args.length == 2 && args[0].equalsIgnoreCase("cancel") && sender instanceof Player && sender.hasPermission("akrbores.cancel")) {
            Player player = (Player) sender;
            List<String> cancelCompletions = new ArrayList<>();
            cancelCompletions.add("all");
            for (Location loc : boreManager.boreLocations.keySet()) {
                if (player.hasPermission("akrbores.cancel.others") || boreManager.isBoreOwner(loc, player.getUniqueId())) {
                    String uniqueId = boreManager.getBoreUniqueId(loc);
                    if (uniqueId != null) {
                        cancelCompletions.add(uniqueId);
                    }
                }
            }
            return cancelCompletions.stream()
                    .filter(s -> s.toLowerCase().startsWith(args[1].toLowerCase()))
                    .collect(Collectors.toList());
        }

        if (args.length == 2 && args[0].equalsIgnoreCase("set") && sender instanceof Player && sender.hasPermission("akrbores.set")) {
            return configManager.getBoreConfigs().keySet().stream()
                    .filter(s -> s.toLowerCase().startsWith(args[1].toLowerCase()))
                    .collect(Collectors.toList());
        }

        return completions;
    }
}
