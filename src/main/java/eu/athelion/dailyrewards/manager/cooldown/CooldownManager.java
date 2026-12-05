package eu.athelion.dailyrewards.manager.cooldown;

import eu.athelion.dailyrewards.DailyRewardsPlugin;
import eu.athelion.dailyrewards.data.DataManager;
import eu.athelion.dailyrewards.manager.reward.Reward;
import eu.athelion.dailyrewards.user.User;

import java.util.HashMap;
import java.util.Map;
import java.util.logging.Level;

public class CooldownManager {
	private static final int SAVE_ATTEMPTS = 3;
	private static final long RETRY_DELAY_TICKS = 100L;

	/**
	 * Applies the new cooldown to the cached user data right away and only then
	 * queues the persistent write. Doing it the other way around leaves a window
	 * in which the reward still reads as claimable, so a second click in the same
	 * tick would hand out the reward twice.
	 */
	public static void setCooldown(final User user, Reward reward) {
		final Map<String, Object> changes = new HashMap<String, Object>() {{
			put(reward.getName(), System.currentTimeMillis() + reward.getCooldown());
		}};

		user.updateData(changes);

		save(user, reward.getName(), changes, 1);
	}

	/**
	 * The reward has already been handed out at this point. A write that fails
	 * (database briefly unreachable, disk error) used to be logged and forgotten,
	 * leaving the reward claimable again after the next join. It is retried a few
	 * times, and reported loudly when it cannot be saved at all.
	 */
	private static void save(final User user, final String rewardName, final Map<String, Object> changes, final int attempt) {
		final DailyRewardsPlugin plugin = DailyRewardsPlugin.get();

		plugin.runAsync(() -> {
			// Changed in the meantime (an admin reset it), that write is the newer one.
			if (attempt > 1 && !changes.get(rewardName).equals(user.getData().get(rewardName))) {
				return;
			}

			boolean saved = false;
			try {
				// Nothing is written when the player has no row or file section yet,
				// e.g. because creating it failed on join. Create it before retrying.
				if (attempt > 1) DataManager.initiatePlayer(user.getPlayer());
				saved = DataManager.updateValues(user.getPlayer().getUniqueId(), user, changes);
			} catch (RuntimeException ex) {
				plugin.getLogger().log(Level.WARNING, String.format(
						"Saving the %s cooldown of %s failed.", rewardName, user.getPlayer().getName()), ex);
			}

			if (saved) {
				return;
			}

			// The scheduler does not accept tasks while the plugin is shutting down.
			if (attempt >= SAVE_ATTEMPTS || !plugin.isEnabled()) {
				plugin.getLogger().severe(String.format(
						"The %s cooldown of %s (%s) could not be saved after %d attempt(s). "
								+ "The reward was handed out and can be claimed again after the player rejoins.",
						rewardName, user.getPlayer().getName(), user.getPlayer().getUniqueId(), attempt));
				return;
			}

			plugin.runDelayed(() -> save(user, rewardName, changes, attempt + 1), RETRY_DELAY_TICKS);
		});
	}
}
