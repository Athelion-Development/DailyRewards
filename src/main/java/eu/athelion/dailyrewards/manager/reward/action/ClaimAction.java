package eu.athelion.dailyrewards.manager.reward.action;

import eu.athelion.dailyrewards.DailyRewardsPlugin;
import eu.athelion.dailyrewards.api.event.PlayerClaimRewardEvent;
import eu.athelion.dailyrewards.api.event.PlayerPreClaimRewardEvent;
import eu.athelion.dailyrewards.configuration.file.Config;
import eu.athelion.dailyrewards.configuration.file.Lang;
import eu.athelion.dailyrewards.manager.MenuManager;
import eu.athelion.dailyrewards.manager.cooldown.Cooldown;
import eu.athelion.dailyrewards.manager.cooldown.CooldownManager;
import eu.athelion.dailyrewards.manager.reward.ActionsExecutor;
import eu.athelion.dailyrewards.manager.reward.Reward;
import eu.athelion.dailyrewards.manager.reward.RewardType;
import eu.athelion.dailyrewards.manager.reward.action.checker.AvailableSlotsInInventoryChecker;
import eu.athelion.dailyrewards.manager.reward.action.checker.Checker;
import eu.athelion.dailyrewards.manager.reward.action.checker.DisabledWorldCheck;
import eu.athelion.dailyrewards.manager.reward.action.checker.EnoughPlayTimeChecker;
import eu.athelion.dailyrewards.manager.reward.action.response.ActionResponse;
import eu.athelion.dailyrewards.manager.reward.action.response.ClaimActionResponse;
import eu.athelion.dailyrewards.user.User;
import eu.athelion.dailyrewards.user.UserHandler;
import eu.athelion.dailyrewards.util.PermissionUtil;
import eu.athelion.dailyrewards.util.PlayerUtil;
import eu.athelion.dailyrewards.util.TextUtil;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

public class ClaimAction implements RewardAction<RewardType> {
    private final CommandSender executor;
    private final List<Checker> checkers;
    private boolean announce = true;
    private boolean menuShouldOpen = Config.OPEN_MENU_AFTER_CLAIMING.asBoolean();

    public ClaimAction(CommandSender executor) {
        this.executor = executor;

        checkers = new ArrayList<Checker>() {{
            List<String> disabledWorlds = Config.DISABLED_WORLDS.asReplacedList();
            if (disabledWorlds != null && !disabledWorlds.isEmpty()) add(new DisabledWorldCheck(disabledWorlds));
            if (Config.CHECK_FOR_FULL_INVENTORY.asBoolean()) add(new AvailableSlotsInInventoryChecker());
            if (Config.FIRST_TIME_JOIN_REQUIRED_PLAY_TIME.asInt() > 0) add(new EnoughPlayTimeChecker());
        }};
    }

    @Override
    public ActionResponse execute(OfflinePlayer offlinePlayer, RewardType type) {
        final User user = UserHandler.getUser(offlinePlayer.getUniqueId());
        if (user == null) {
            // Data is still loading (or failed to load) right after joining.
            if (offlinePlayer.isOnline() && announce) {
                executor.sendMessage(Lang.LOADING.asColoredString(offlinePlayer.getPlayer()));
            }
            return ActionResponse.Type.UNAVAILABLE_PLAYER;
        }
        if (!user.isOnline()) {
            return ActionResponse.Type.UNAVAILABLE_PLAYER;
        }

        final Player player = offlinePlayer.getPlayer();
        final Reward reward = DailyRewardsPlugin.getRewardManager()
                .getRewardByType(type)
                .orElse(null);

        if (reward == null) {
            player.sendMessage(Lang.REWARD_DISABLED.asColoredString(player));
            return ClaimActionResponse.UNAVAILABLE_REWARD;
        }

        if (!PermissionUtil.hasPermission(player, type.getPermission())) {
            //if (!player.hasPermission(type.getPermission())) {
            //if (!fromCommand) return;
            if (announce) player.sendMessage(Lang.INSUFFICIENT_PERMISSION.asColoredString(player)
                    .replace("%permission%", type.getPermission()));
            return ClaimActionResponse.INSUFFICIENT_PERMISSIONS;
        }

        for (Checker checker : getCheckers()) {
            if (PermissionUtil.hasPermission(player, checker.getBypassPermission())) {
                continue;
            }

            if (!checker.check(player)) {
                if (announce) player.sendMessage(checker.getFailedCheckMessage());
                return checker.getClaimActionResponse();
            }
        }

        Cooldown cooldown = user.getCooldown(reward.getType());
        if (cooldown.isClaimable()) {
            final List<String> rewardActions = TextUtil.replaceList(PermissionUtil.hasPremium(player, type) ? reward.getPremiumRewards() : reward.getDefaultRewards(), new HashMap<String, String>() {{
                put("player", player.getName());
            }});

            // Only fired for a claim that is actually about to happen; it used to
            // fire on every click, also without permission or while on cooldown.
            PlayerPreClaimRewardEvent playerPreClaimRewardEvent = new PlayerPreClaimRewardEvent(player, reward.getType(), rewardActions);
            Bukkit.getPluginManager().callEvent(playerPreClaimRewardEvent);

            if (playerPreClaimRewardEvent.isCancelled()) {
                return ClaimActionResponse.UNKNOWN;
            }

            // Parsed before the cooldown is applied: anything going wrong with the
            // configured lines must not leave the player on cooldown empty-handed.
            // After the event, listeners may have changed the lines.
            final List<eu.athelion.dailyrewards.manager.reward.RewardAction> parsedActions =
                    TextUtil.findAndReturnActions(rewardActions);

            // Claim the reward before running any action, so a second click that
            // lands while the actions are still executing is rejected.
            CooldownManager.setCooldown(user, reward);

            if (rewardActions.isEmpty()) {
                player.sendMessage(Lang.REWARDS_ARE_NOT_SET.asColoredString(player));
            } else {
                PlayerClaimRewardEvent playerClaimRewardEvent = new PlayerClaimRewardEvent(player, reward.getType());
                Bukkit.getPluginManager().callEvent(playerClaimRewardEvent);

                ActionsExecutor.executeActions(
                        player,
                        reward.getName(),
                        parsedActions
                );
            }

            if (announce) {
                PlayerUtil.playSound(player, reward.getSound());

                if (Config.ANNOUNCE_ENABLED.asBoolean()) {
                    Bukkit.broadcastMessage((PermissionUtil.hasPremium(player, type) ? reward.getCollectedPremiumMessage(player) : reward.getCollectedMessage(player)).replace("%player%", player.getName()));
                }
            }
            // Only our own menu; auto-claim and commands used to close whatever the
            // player had open (a chest, a login GUI, another plugin's menu).
            if (!menuShouldOpen && isViewingRewardsMenu(player)) player.closeInventory();

        } else {
            if (!menuShouldOpen) {
                player.sendMessage(Lang.COOLDOWN_MESSAGE.asReplacedString(player, new HashMap<String, String>() {{
                    put("%type%", type.getPlaceholder());
                    put("%time%", cooldown.getFormat(reward.getCooldownFormat()));
                }}));
            }
            PlayerUtil.playSound(player, Config.UNAVAILABLE_REWARD_SOUND.asUppercase());
            return ClaimActionResponse.ON_COOLDOWN;
        }

        return ActionResponse.Type.PROCEEDED;
    }

    private static boolean isViewingRewardsMenu(Player player) {
        return player.getOpenInventory().getTopInventory().getHolder() instanceof MenuManager.RewardsInventoryHolder;
    }

    @Override
    public boolean menuShouldOpen() {
        return menuShouldOpen;
    }

    public ClaimAction disableAnnounce() {
        this.announce = false;
        return this;
    }

    public ClaimAction disableMenuOpening() {
        this.menuShouldOpen = false;
        return this;
    }

    @Override
    public CommandSender getExecutor() {
        return executor;
    }

    @Override
    public PermissionUtil.Permission getPermission() {
        return null;
    }

    @Override
    public List<Checker> getCheckers() {
        return checkers;
    }
}