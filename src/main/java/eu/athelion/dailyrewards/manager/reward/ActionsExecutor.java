package eu.athelion.dailyrewards.manager.reward;

import com.cryptomorin.xseries.messages.ActionBar;
import com.google.common.base.Splitter;
import eu.athelion.dailyrewards.DailyRewardsPlugin;
import eu.athelion.dailyrewards.util.PlayerUtil;
import eu.athelion.dailyrewards.util.TextUtil;
import eu.athelion.dailyrewards.util.builder.CustomFireworkBuilder;
import org.bukkit.entity.Player;

import java.util.*;
import java.util.logging.Level;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ActionsExecutor {
    private static final Pattern placeholderPattern = Pattern.compile("%\\w+%");

    public static void executeActions(Player player, String rewardIdentifier, List<RewardAction> actions) {
        final Set<String> words = new HashSet<>();

        // Left null until an action actually sets them, so rewards without a
        // title/subtitle do not blank out whatever is on screen.
        final String[] titleText = new String[2];


        actions.forEach(action -> {
            // The cooldown is already applied at this point, so one broken line must
            // not cost the player the rest of the reward.
            try {
                String line = action.getStatement();

                Matcher matcher = placeholderPattern.matcher(line);

                while (matcher.find()) {
                    words.add(matcher.group());
                }

                for (String word : words) {
                    switch (word) {
                        case "%player%":
                            line = line.replace(word, player.getName());
                            break;
                        case "%type%":
                            line = line.replace(word, rewardIdentifier);
                            break;
                    }
                }

                String lineWithPlaceholders = TextUtil.applyPlaceholdersToString(player, line);
                String coloredLine = TextUtil.colorize(lineWithPlaceholders);

                switch (action.getActionType()) {
                    case CONSOLE:
                        DailyRewardsPlugin.get().runSync(() ->
                                DailyRewardsPlugin.get().executeCommandAsConsole(lineWithPlaceholders)
                        );
                        break;
                    case PLAYER:
                        // performCommand expects the command without a leading slash,
                        // but configs are commonly written with one.
                        player.performCommand(lineWithPlaceholders.startsWith("/")
                                ? lineWithPlaceholders.substring(1)
                                : lineWithPlaceholders);
                        break;
                    case MESSAGE:
                        TextUtil.sendListToPlayer(player, Splitter.on("|").splitToList(coloredLine));
                        break;
                    case ACTIONBAR:
                        // Player.Spigot#sendMessage(ChatMessageType, ...) only exists
                        // from 1.9, XSeries sends the packet itself on 1.8.
                        ActionBar.sendActionBar(player, coloredLine);
                        break;
                    case TITLE:
                        titleText[0] = coloredLine;
                        break;
                    case SUBTITLE:
                        titleText[1] = coloredLine;
                        break;
                    case SOUND:
                        PlayerUtil.playSound(player, line.toUpperCase(Locale.ENGLISH));
                        break;
                    case FIREWORK:
                        CustomFireworkBuilder
                                .fromString(line)
                                .launch(player.getLocation());
                        break;
                }
            } catch (Exception | LinkageError exception) {
                // LinkageError: an API missing on this server version (NoSuchMethodError
                // and friends), which is not an Exception and used to skip everything
                // after the failing line, including the claim sound and announcement.
                DailyRewardsPlugin.get().getLogger().log(Level.WARNING, String.format(
                        "Failed to run reward action '[%s] %s' of the %s reward for %s",
                        action.getActionType().name().toLowerCase(Locale.ENGLISH), action.getStatement(),
                        rewardIdentifier, player.getName()), exception);
            }
        });


        if (titleText[0] != null || titleText[1] != null) {
            player.sendTitle(
                    titleText[0] == null ? " " : titleText[0],
                    titleText[1] == null ? " " : titleText[1]
            );
        }
    }
}
