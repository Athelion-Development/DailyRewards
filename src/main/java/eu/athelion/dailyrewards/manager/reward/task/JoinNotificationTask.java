package eu.athelion.dailyrewards.manager.reward.task;

import eu.athelion.dailyrewards.DailyRewardsPlugin;
import eu.athelion.dailyrewards.configuration.file.Config;
import eu.athelion.dailyrewards.configuration.file.Lang;
import eu.athelion.dailyrewards.manager.Setting;
import eu.athelion.dailyrewards.user.User;
import eu.athelion.dailyrewards.util.PermissionUtil;
import eu.athelion.dailyrewards.util.PlayerUtil;
import eu.athelion.dailyrewards.util.VersionUtil;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class JoinNotificationTask implements Task {
    private final Map<User, Long> playerRewardCheckTimes = new ConcurrentHashMap<>();
    private final Map<UUID, User> usersHashMap;

    public JoinNotificationTask(Map<UUID, User> usersHashMap) {
        this.usersHashMap = usersHashMap;
    }

    public void addUser(User user) {
        if (user.getAvailableRewards().isEmpty()) {
            return;
        }

        if (user.hasSettingEnabled(Setting.AUTO_CLAIM)) {
            return;
        }

        if (!user.hasSettingEnabled(Setting.JOIN_NOTIFICATION)) {
            return;
        }

        if (!PermissionUtil.hasPermission(user.getPlayer(), PermissionUtil.Permission.JOIN_NOTIFICATION_SETTING)) {
            return;
        }

        long checkTime = System.currentTimeMillis() + (Config.JOIN_NOTIFICATION_DELAY.asInt() * 1000L);

        playerRewardCheckTimes.put(user, checkTime);
    }

    @Override
    public BukkitRunnable get() {
        return new BukkitRunnable() {
            @Override
            public void run() {
                long currentTime = System.currentTimeMillis();

                for (User user : usersHashMap.values()) {
                    if (!playerRewardCheckTimes.containsKey(user)) continue;

                    long checkTime = playerRewardCheckTimes.get(user);
                    if (currentTime >= checkTime) {
                        playerRewardCheckTimes.remove(user);
                        // Only the scan runs async, everything touching the player
                        // has to go back to the thread owning them.
                        DailyRewardsPlugin.get().runAtEntity(user.getPlayer(), () -> sendNotification(user));
                    }
                }
            }
        };
    }

    private void sendNotification(final User user) {
        final Player player = user.getPlayer();
        if (!player.isOnline()) {
            return;
        }

        // config.yml says players in disabled worlds get no notification; they
        // could not claim there anyway.
        final List<String> disabledWorlds = Config.DISABLED_WORLDS.asReplacedList();
        if (disabledWorlds != null
                && !PermissionUtil.hasPermission(player, PermissionUtil.Permission.DISABLED_WORLDS_BYPASS)
                && disabledWorlds.stream().anyMatch(world -> world.equalsIgnoreCase(player.getWorld().getName()))) {
            return;
        }

        PlayerUtil.playSound(player, Config.JOIN_NOTIFICATION_SOUND.asString());

        for (String line : Lang.JOIN_NOTIFICATION.asReplacedList(new HashMap<String, String>() {{
            put("%player%", player.getName());
            put("%rewards%", String.valueOf(user.getAvailableRewards().size()));
        }})) {
            BaseComponent[] msg = TextComponent.fromLegacyText(line);

            for (BaseComponent bc : msg) {
                // The BaseComponent[] constructor is deprecated but exists on every version;
                // hover.content.Text only exists from 1.16 and broke 1.13-1.15.
                if (!VersionUtil.isLegacyVersion()) bc.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, TextComponent.fromLegacyText(Lang.JOIN_HOVER_MESSAGE.asColoredString(player))));
                bc.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, Config.JOIN_NOTIFICATION_COMMAND.asString().replace("%player%", player.getName())));
            }

            player.spigot().sendMessage(msg);
        }
    }

    public Map<User, Long> getPlayerRewardCheckTimes() {
        return playerRewardCheckTimes;
    }
}
