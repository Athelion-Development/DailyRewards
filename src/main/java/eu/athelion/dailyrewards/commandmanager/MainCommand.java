package eu.athelion.dailyrewards.commandmanager;

import eu.athelion.dailyrewards.configuration.file.Lang;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;

import java.util.*;
import java.util.stream.Collectors;

public abstract class MainCommand implements TabExecutor {
    protected final List<SubCommand> subCommands = new ArrayList<>();

    protected final Lang noPermMessage;
    protected final ArgumentMatcher argumentMatcher;

    public MainCommand(Lang noPermissionMessage, ArgumentMatcher argumentMatcher) {
        this.noPermMessage = noPermissionMessage;
        this.argumentMatcher = argumentMatcher;

        registerSubCommands();
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, String[] args) {
        if (args.length == 0) {
            perform(sender);
            return true;
        }

        SubCommand subCommand = subCommands.stream().filter(sc -> sc.getName().equalsIgnoreCase(args[0])).findAny().orElse(getDefaultSyntax());

        if (subCommand == null) {
            sender.sendMessage(Lang.UNKNOWN_COMMAND.asColoredString());
            return false;
        }

        if (subCommand.getPermission() == null || sender.hasPermission(subCommand.getPermission()))
            subCommand.perform(sender, Arrays.copyOfRange(args, 1, args.length));
        else
            sender.sendMessage(noPermMessage.asColoredString().replace("%permission%", subCommand.getPermission()));

        return true;
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, String[] args) {
        if (args.length == 0)
            return null;

        if (args.length == 1) {
            List<String> subCommandsTC = subCommands.stream().filter(sc -> sc.getPermission() == null || sender.hasPermission(sc.getPermission())).map(SubCommand::getName).collect(Collectors.toList());
            return getMatchingStrings(subCommandsTC, args[args.length - 1], argumentMatcher);
        }

        SubCommand subCommand = subCommands.stream().filter(sc -> sc.getName().equalsIgnoreCase(args[0])).findAny().orElse(null);

        if (subCommand == null) {
            return null;
        }

        // Nothing to suggest for a subcommand the sender may not run; /reward reset
        // used to list the online players to everyone.
        if (subCommand.getPermission() != null && !sender.hasPermission(subCommand.getPermission())) {
            return Collections.emptyList();
        }

        List<String> subCommandTB = subCommand.getTabCompletion(sender, args.length - 2, args);

        return getMatchingStrings(subCommandTB, args[args.length - 1], argumentMatcher);
    }

    private static List<String> getMatchingStrings(List<String> tabCompletions, String arg, ArgumentMatcher argumentMatcher) {
        if (tabCompletions == null || arg == null)
            return null;

        List<String> result = argumentMatcher.filter(tabCompletions, arg);

        Collections.sort(result);

        return result;
    }

    public void registerMainCommand(JavaPlugin plugin, String cmdName) {
        PluginCommand cmd = plugin.getCommand(cmdName);
        if (cmd == null) {
            plugin.getLogger().warning("Command /" + cmdName + " is missing from plugin.yml and was not registered.");
            return;
        }

        cmd.setExecutor(this);
        cmd.setTabCompleter(this);
        cmd.setPermissionMessage(noPermMessage.asColoredString());
    }

    /**
     * Names of the online players the sender is able to see, so tab completion
     * does not give away vanished players.
     */
    public static List<String> visiblePlayerNames(CommandSender sender) {
        final Player viewer = sender instanceof Player ? (Player) sender : null;
        return Bukkit.getOnlinePlayers().stream()
                .filter(player -> viewer == null || viewer.canSee(player))
                .map(Player::getName)
                .collect(Collectors.toList());
    }

    protected abstract void registerSubCommands();

    protected abstract void perform(CommandSender sender);

    protected SubCommand getDefaultSyntax() {
        return subCommands.stream().filter(sc -> sc.getName().equalsIgnoreCase("default")).findAny().orElse(null);
    }

    public List<SubCommand> getSubCommands() {
        return subCommands;
    }
}