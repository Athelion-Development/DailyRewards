package eu.athelion.dailyrewards.hook.register;

import eu.athelion.dailyrewards.DailyRewardsPlugin;
import eu.athelion.dailyrewards.hook.Hook;
import eu.athelion.dailyrewards.hook.HookManager;
import eu.athelion.dailyrewards.user.User;
import eu.athelion.dailyrewards.user.UserHandler;
import fr.xephi.authme.events.LoginEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.event.EventHandler;
import org.jetbrains.annotations.Nullable;

public class AuthMeHook implements Hook<Void> {
    private boolean isHooked;

    /**
     * Only when AuthMe actually enabled (it is a softdepend, so it enables first).
     * A loaded but failed AuthMe used to suppress every join notification and
     * auto-claim, because the login event never came.
     */
    private boolean hook(){
        final Plugin authMe = DailyRewardsPlugin.get().getServer().getPluginManager().getPlugin("AuthMe");
        return authMe != null && authMe.isEnabled();
    }

    @Override
    public void register() {
        isHooked = hook();
        if (isHooked) {
            DailyRewardsPlugin.get().registerListeners(new AuthMeLoginListener());
            HookManager.setAuthUsed(true);
        }
    }

    @Override
    public boolean isOn() {
        return isHooked;
    }

    @Override
    public @Nullable Void getApi() {
        return null;
    }

    private static class AuthMeLoginListener extends LoginListener<LoginEvent> {
        @Override
        @EventHandler
        public void onLogin(final LoginEvent event) {
            UserHandler.runWhenReady(event.getPlayer(), (user) -> {
                DailyRewardsPlugin.getUserHandler().getAutoClaimTask().addUser(user);
                DailyRewardsPlugin.getUserHandler().getJoinNotificationTask().addUser(user);
            });
        }
    }
}