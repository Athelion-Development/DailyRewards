package eu.athelion.dailyrewards;

import com.tcoded.folialib.FoliaLib;
import eu.athelion.dailyrewards.commandmanager.command.RewardMainCommand;
import eu.athelion.dailyrewards.commandmanager.command.RewardsMainCommand;
import eu.athelion.dailyrewards.data.DataManager;
import eu.athelion.dailyrewards.data.PlayerData;
import eu.athelion.dailyrewards.configuration.file.Config;
import eu.athelion.dailyrewards.hook.HookManager;
import eu.athelion.dailyrewards.hook.register.PlaceholderApiHook;
import eu.athelion.dailyrewards.manager.MenuManager;
import eu.athelion.dailyrewards.manager.backend.MySQLManager;
import eu.athelion.dailyrewards.manager.reward.RewardManager;
import eu.athelion.dailyrewards.updatechecker.UpdateChecker;
import eu.athelion.dailyrewards.updatechecker.UpdateNotificator;
import eu.athelion.dailyrewards.user.User;
import eu.athelion.dailyrewards.user.UserHandler;
import eu.athelion.dailyrewards.util.VersionUtil;
import eu.athelion.dailyrewards.util.builder.FireworkDamageListener;
import io.github.g00fy2.versioncompare.Version;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.Listener;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitScheduler;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.*;
import java.util.logging.Level;

public final class DailyRewardsPlugin extends JavaPlugin {
    private static final int RESOURCE_ID = 81780;

    private static DailyRewardsPlugin plugin;
    private static ExecutorService executorService;
    private static String latestVersion;
    private static FoliaLib foliaLib;

    private static ConsoleCommandSender console;

    private static RewardManager rewardManager;
    private static MenuManager menuManager;
    private static UserHandler userHandler;
    private PluginManager pluginManager;

    public static DailyRewardsPlugin get() {
        return DailyRewardsPlugin.plugin;
    }
    public static FoliaLib getFoliaLib() { return foliaLib; }

    @Override
    public void onEnable() {
        setPlugin(this);
        executorService = Executors.newSingleThreadExecutor();
        foliaLib = new FoliaLib(this);

        setConsole(get().getServer().getConsoleSender());
        setPluginManager(getServer().getPluginManager());

        HookManager.hook();

        File langFolder = new File(getDataFolder(), "lang");
        if (!langFolder.exists()) {
            langFolder.mkdirs();
        }

        String[] languages = {
                "English", "Czech", "Chinese", "French", "Portuguese", "Romanian", "Ukrainian",
                "German", "Polish", "Russian", "Turkish", "Spanish", "Finnish",
        };

        for (String language : languages) {
            copyResource("lang/" + language + ".yml");
        }

        Config.reload();

        if (Config.UPDATE_CHECKER.asBoolean()) {
            new UpdateNotificator();

            new UpdateChecker(RESOURCE_ID).getVersion(pluginVersion -> {
                setLatestVersion(pluginVersion);

                final String actualVersion = getDescription().getVersion();
                Version version = new Version(pluginVersion);
                final boolean isNewerVersion = version.isHigherThan(actualVersion);
                final boolean isDevelopmentBuild = version.isLowerThan(actualVersion);

                if (isDevelopmentBuild) {
                    getLogger().info(String.format("You are running a development build (%s).", actualVersion));
                } else {

                    if (isNewerVersion) {
                        getLogger().info(String.format("There is a new v%s update available (You are running v%s).\n" +
                                "Outdated versions are no longer supported, get the latest one here: " +
                                "https://www.spigotmc.org/resources/%%E2%%9A%%A1-daily-weekly-monthly-rewards-mysql-hex-colors-support-1-8-1-19-3.81780/", pluginVersion, actualVersion));
                    } else {
                        getLogger().info(String.format("You are running the latest release (%s).", pluginVersion));
                    }
                }

                VersionUtil.setLatestVersion(!isNewerVersion);
            });
        }

        MySQLManager.init();

        setRewardManager(new RewardManager());
        setMenuManager(new MenuManager());
        setUserHandler(new UserHandler());

        // Players already online (e.g. after /reload) never fire a join event.
        // This used to happen in onLoad, which runs before the plugin instance and
        // the backend are set up and broke data loading until the next restart.
        for (Player player : getServer().getOnlinePlayers()) {
            DataManager.loadPlayerDataAsync(player, data -> {
                if (player.isOnline()) UserHandler.addUser(new User(player, data));
            });
        }

        registerCommands();
        registerListeners(new FireworkDamageListener());

        ConsoleCommandSender console = getConsole();

        console.sendMessage(" ");
        console.sendMessage(" ");
        console.sendMessage(" ");
        console.sendMessage(ChatColor.GOLD + "[DailyRewards] Unleash the full potential of DailyRewards by upgrading to ULTIMATE!");
        console.sendMessage(ChatColor.GOLD + "[DailyRewards] Get it from https://bit.ly/ultimate-rewards");
        console.sendMessage(" ");
        console.sendMessage(" ");
        console.sendMessage(" ");
    }

    @Override
    public void onDisable() {
        closeMenus();

        final PlaceholderApiHook placeholderApiHook = HookManager.getPlaceholderApiHook();
        if (placeholderApiHook != null) placeholderApiHook.unregister();

        // Let queued saves (e.g. a cooldown set right before the shutdown) finish,
        // otherwise the reward could be claimed again after the restart.
        if (executorService != null) {
            executorService.shutdown();
            try {
                if (!executorService.awaitTermination(10, TimeUnit.SECONDS)) {
                    getLogger().warning("Pending data saves did not finish within 10 seconds.");
                    executorService.shutdownNow();
                }
            } catch (InterruptedException e) {
                executorService.shutdownNow();
                Thread.currentThread().interrupt();
            }
        }

        // Only after the saves above, they still need the connection pool.
        MySQLManager.close();
        PlayerData.removeConfigs();
    }

    /**
     * The click listeners are gone once the plugin is disabled, so a menu left
     * open (/reload, a plugin manager) would let the player take its items out.
     * Folia has no reload, and its players cannot be touched from this thread.
     */
    private void closeMenus() {
        if (foliaLib == null || foliaLib.isFolia()) return;

        for (Player player : getServer().getOnlinePlayers()) {
            try {
                final InventoryHolder holder = player.getOpenInventory().getTopInventory().getHolder();
                if (holder instanceof MenuManager.RewardsInventoryHolder
                        || holder instanceof MenuManager.RewardSettingsInventoryHolder) {
                    player.closeInventory();
                }
            } catch (RuntimeException ex) {
                getLogger().log(Level.WARNING, "Could not close the menu of " + player.getName(), ex);
            }
        }
    }

    private void copyResource(String resourcePath) {
        File outFile = new File(getDataFolder(), resourcePath);
        if (!outFile.exists()) {
            try (InputStream in = getResource(resourcePath)) {
                if (in == null) {
                    getLogger().log(Level.SEVERE, "Resource " + resourcePath + " not found in the plugin JAR!");
                    return;
                }
                outFile.getParentFile().mkdirs();
                Files.copy(in, outFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
                getLogger().log(Level.INFO, "Resource " + resourcePath + " successfully copied.");
            } catch (IOException e) {
                getLogger().log(Level.SEVERE, "Failed to copy resource " + resourcePath, e);
            }
        }
    }

    public void registerListeners(Listener... listeners) {
        for (Listener listener : listeners) {
            getServer().getPluginManager().registerEvents(listener, this);
        }
    }

    private void registerCommands() {
        new RewardMainCommand().registerMainCommand(this, "reward");
        new RewardsMainCommand().registerMainCommand(this, "rewards");

        // The command names from plugin.yml, not their aliases: an alias taken by
        // another plugin resolved to null and the plugin failed to enable.
        new RewardMainCommand().registerMainCommand(this, "dailyreward");
        new RewardsMainCommand().registerMainCommand(this, "dailyrewards");
    }

    public void executeCommandAsConsole(String command) {
        getServer().dispatchCommand(getServer().getConsoleSender(), command);
    }

    public void runDelayed(Runnable runnable, long delay) {
        if (getFoliaLib().isFolia()) {
            getFoliaLib().getScheduler().runLater(runnable, delay);
        } else getScheduler().runTaskLater(this, runnable, delay);
    }

    @SuppressWarnings("unused")
    public void runSync(Runnable runnable) {
        if (getFoliaLib().isFolia()) {
            getFoliaLib().getScheduler().runNextTick(task -> runnable.run());
        } else getScheduler().runTask(this, runnable);
    }

    /**
     * Runs the task on the thread owning the entity. Anything touching a player
     * (sounds, titles, inventories) has to go through here instead of runSync,
     * otherwise it ends up on the wrong region thread on Folia.
     */
    public void runAtEntity(Entity entity, Runnable runnable) {
        if (getFoliaLib().isFolia()) {
            getFoliaLib().getScheduler().runAtEntity(entity, task -> runnable.run());
        } else getScheduler().runTask(this, runnable);
    }

    public void runAtEntityLater(Entity entity, Runnable runnable, long delay) {
        if (getFoliaLib().isFolia()) {
            getFoliaLib().getScheduler().runAtEntityLater(entity, runnable, delay);
        } else getScheduler().runTaskLater(this, runnable, delay);
    }

    public void runAsync(Runnable runnable) {
        // submit() parks any exception in a Future nobody reads, so failed loads
        // and saves used to disappear without a trace.
        executorService.execute(() -> {
            try {
                runnable.run();
            } catch (Throwable throwable) {
                getLogger().log(Level.SEVERE, "An asynchronous task failed", throwable);
            }
        });
    }

    public BukkitScheduler getScheduler() {
        return getServer().getScheduler();
    }

    public static boolean isWithinMainThread() {
        return Bukkit.isPrimaryThread();
    }

    public static void setPlugin(DailyRewardsPlugin plugin) {
        DailyRewardsPlugin.plugin = plugin;
    }

    public static String getLatestVersion() {
        return latestVersion;
    }

    public static void setLatestVersion(String latestVersion) {
        DailyRewardsPlugin.latestVersion = latestVersion;
    }

    public static ConsoleCommandSender getConsole() {
        return console;
    }

    public static void setConsole(ConsoleCommandSender console) {
        DailyRewardsPlugin.console = console;
    }

    public static RewardManager getRewardManager() {
        return rewardManager;
    }

    public static void setRewardManager(RewardManager rewardManager) {
        DailyRewardsPlugin.rewardManager = rewardManager;
    }

    public static MenuManager getMenuManager() {
        return menuManager;
    }

    public static void setMenuManager(MenuManager menuManager) {
        DailyRewardsPlugin.menuManager = menuManager;
    }

    public static UserHandler getUserHandler() {
        return userHandler;
    }

    public static void setUserHandler(UserHandler userHandler) {
        DailyRewardsPlugin.userHandler = userHandler;
    }

    public PluginManager getPluginManager() {
        return pluginManager;
    }

    public void setPluginManager(PluginManager pluginManager) {
        this.pluginManager = pluginManager;
    }

    /**
     * @return false when config.yml could not be read and nothing was changed
     */
    public boolean reloadPlugin() {
        if (!Config.reload()) {
            return false;
        }

        DailyRewardsPlugin.getRewardManager().loadRewards();
        DailyRewardsPlugin.getMenuManager().loadBackgroundFiller();
        return true;
    }
}