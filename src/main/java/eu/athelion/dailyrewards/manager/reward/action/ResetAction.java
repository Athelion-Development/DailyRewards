package eu.athelion.dailyrewards.manager.reward.action;

import eu.athelion.dailyrewards.data.DataManager;
import eu.athelion.dailyrewards.data.PlayerData;
import eu.athelion.dailyrewards.configuration.file.Lang;
import eu.athelion.dailyrewards.manager.reward.RewardType;
import eu.athelion.dailyrewards.manager.reward.action.checker.Checker;
import eu.athelion.dailyrewards.manager.reward.action.response.ActionResponse;
import eu.athelion.dailyrewards.manager.reward.action.response.ResetActionResponse;
import eu.athelion.dailyrewards.user.User;
import eu.athelion.dailyrewards.user.UserHandler;
import eu.athelion.dailyrewards.util.PermissionUtil;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;

public class ResetAction implements RewardAction<String> {
    private final CommandSender executor;

    public ResetAction(CommandSender executor) {
        this.executor = executor;
    }

    @Override
    public ActionResponse execute(OfflinePlayer offlinePlayer, String typeString) {
        final UUID uuid = offlinePlayer.getUniqueId();
        String nickname = offlinePlayer.getName() == null ? "Unknown" : offlinePlayer.getName();

        // No hasPlayedBefore() check: with a shared database the player may only
        // ever have joined another server of the network. Whether there is
        // anything to reset is answered by the storage below.
        HashMap<String, Object> changes;

        if (typeString.equalsIgnoreCase("all")) {
            changes = new HashMap<String, Object>() {{
                put(RewardType.DAILY.toString(), 0L);
                put(RewardType.WEEKLY.toString(), 0L);
                put(RewardType.MONTHLY.toString(), 0L);
            }};

        } else {
            final RewardType type = RewardType.findByName(typeString);
            if (type == null) {
                executor.sendMessage(Lang.INCOMPLETE_REWARD_RESET.asColoredString());
                return ResetActionResponse.INCOMPLETE_REWARD_RESET;
            }

            changes = new HashMap<String, Object>() {{
                put(type.toString(), 0L);
            }};
        }

        // Looked up by UUID, getPlayer() is null for offline players.
        final User user = UserHandler.getUser(uuid);
        boolean updated = DataManager.updateValues(uuid, user, changes);

        // The file of an offline player was read just for this and would stay in
        // memory until the next restart.
        if (user == null && !DataManager.isUsingMysql()) {
            PlayerData.unload(uuid);
        }

        if (updated) {
            executor.sendMessage(Lang.REWARD_RESET.asColoredString().replace("%type%", typeString).replace("%player%", nickname));
        } else {
            executor.sendMessage(Lang.UNAVAILABLE_PLAYER.asColoredString().replace("%player%", nickname));
        }

        return ActionResponse.Type.PROCEEDED;
    }

    @Override
    public boolean menuShouldOpen() {
        return false;
    }

    @Override
    public CommandSender getExecutor() {
        return executor;
    }

    @Override
    public PermissionUtil.Permission getPermission() {
        return PermissionUtil.Permission.RESET_FOR_OTHERS;
    }

    @Override
    public List<Checker> getCheckers() {
        return Collections.emptyList();
    }
}