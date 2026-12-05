package eu.athelion.dailyrewards.manager;

import eu.athelion.dailyrewards.DailyRewardsPlugin;
import eu.athelion.dailyrewards.configuration.file.Config;
import eu.athelion.dailyrewards.configuration.file.Lang;
import eu.athelion.dailyrewards.manager.cooldown.Cooldown;
import eu.athelion.dailyrewards.manager.reward.Reward;
import eu.athelion.dailyrewards.manager.reward.RewardType;
import eu.athelion.dailyrewards.manager.reward.action.ClaimAction;
import eu.athelion.dailyrewards.user.User;
import eu.athelion.dailyrewards.user.UserHandler;
import eu.athelion.dailyrewards.util.ItemBuilder;
import eu.athelion.dailyrewards.util.PermissionUtil;
import eu.athelion.dailyrewards.util.PlayerUtil;
import eu.athelion.dailyrewards.util.TextUtil;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

public class MenuManager implements Listener {
    private ItemStack backgroundItem;

    private final InventoryHolder SETTINGS_MENU_HOLDER = new RewardSettingsInventoryHolder();

    public MenuManager() {
        DailyRewardsPlugin.get().registerListeners(this);
        loadBackgroundFiller();
    }

    public void openRewardsMenu(final Player player, boolean playSound) {
        if (playSound) PlayerUtil.playSound(player, Config.MENU_OPENING_SOUND.asString());
        Runnable runnable = () -> {
            // Data is loaded asynchronously on join, so the menu can be requested
            // before the user exists.
            final User user = UserHandler.getUser(player.getUniqueId());
            if (user == null) {
                if (player.isOnline()) player.sendMessage(Lang.LOADING.asColoredString(player));
                return;
            }

            final int timer = 20;
            // Every menu gets its own holder, so the refresh task can tell this menu
            // apart from a newer one. Comparing titles could not, so every reopen
            // (e.g. each click on a reward) left the old tasks running.
            final RewardsInventoryHolder holder = new RewardsInventoryHolder();
            final Inventory inventory = Bukkit.createInventory(
                    holder,
                    Config.MENU_SIZE.asInt(),
                    TextUtil.applyPlaceholdersToString(player, Lang.MENU_TITLE.asColoredString(player)));

            if (Config.FILL_BACKGROUND_ENABLED.asBoolean()) {
                for (int i = 0; i < Config.MENU_SIZE.asInt(); i++)
                    inventory.setItem(i, backgroundItem);
            }

            if (Config.SETTINGS_ENABLED_IN_MENU.asBoolean())
                setItemSafely(inventory, Config.SETTINGS_POSITION.asSlot(inventory.getSize()), ItemBuilder.from(Config.SETTINGS_ITEM.asAnItem()).setName(Lang.SETTINGS_DISPLAY_NAME.asColoredString(player)).build());

            final List<Runnable> slotUpdates = new ArrayList<>();
            for (Reward reward : DailyRewardsPlugin.getRewardManager().getRewards()) {
                Cooldown cooldown = user.getCooldown(reward.getType());
                for (int slot : reward.getPosition()) {
                    // Slots outside the menu are reported on reload.
                    if (slot < 0 || slot >= inventory.getSize()) continue;

                    slotUpdates.add(() -> {
                        boolean premiumVariant = PermissionUtil.hasPremium(player, reward.getType());
                        boolean claimable = cooldown.isClaimable();
                        inventory.setItem(slot,
                                ItemBuilder.from(
                                                claimable
                                                        ? reward.getAvailableItem()
                                                        : reward.getUnavailableItem()
                                        )
                                        .setGlow(claimable)
                                        .setName(
                                                claimable
                                                        ? TextUtil.applyPlaceholdersToString(player, premiumVariant ? reward.getAvailablePremiumDisplayName() : reward.getAvailableDisplayName())
                                                        : TextUtil.applyPlaceholdersToString(player, reward.getUnavailableDisplayName())
                                        )
                                        .setLore(
                                                claimable
                                                        ? TextUtil.applyPlaceholdersToList(player, premiumVariant ? reward.getAvailablePremiumLore() : reward.getAvailableLore())
                                                        : TextUtil.applyPlaceholdersToList(player, TextUtil.replaceList((premiumVariant ? reward.getUnavailablePremiumLore() : reward.getUnavailableLore()), new HashMap<String, String>() {{
                                                    put("cooldown", cooldown.getFormat(reward.getCooldownFormat()));
                                                }}))
                                        )
                                        .build()
                        );
                    });
                }
            }

            // Fill the slots before opening, then refresh them with a single task
            // for the whole menu that stops once the player is no longer viewing it.
            slotUpdates.forEach(Runnable::run);
            if (DailyRewardsPlugin.getFoliaLib().isFolia()) {
                DailyRewardsPlugin.getFoliaLib().getScheduler().runAtEntityTimer(player, updateTask -> {
                    if (!isViewing(player, holder)) {
                        updateTask.cancel();
                        return;
                    }
                    slotUpdates.forEach(Runnable::run);
                }, timer, timer);
            } else {
                final AtomicReference<BukkitTask> task = new AtomicReference<>();
                task.set(Bukkit.getScheduler().runTaskTimer(DailyRewardsPlugin.get(), () -> {
                    if (!isViewing(player, holder)) {
                        task.get().cancel();
                        return;
                    }
                    slotUpdates.forEach(Runnable::run);
                }, timer, timer));
            }

            player.openInventory(inventory);
        };
        // Opening an inventory has to happen on the thread owning the player; on
        // Folia the global region scheduler used here before is the wrong one.
        DailyRewardsPlugin.get().runAtEntity(player, runnable);
    }

    /**
     * Slots outside the inventory threw and the menu did not open at all.
     * They are reported on reload.
     */
    private static void setItemSafely(Inventory inventory, int slot, ItemStack item) {
        if (slot >= 0 && slot < inventory.getSize()) {
            inventory.setItem(slot, item);
        }
    }

    private static boolean isViewing(Player player, InventoryHolder holder) {
        return player.isOnline() && player.getOpenInventory().getTopInventory().getHolder() == holder;
    }


    public void openSettings(final Player player) {
        if (!PermissionUtil.hasPermission(player, PermissionUtil.Permission.SETTINGS_MENU)) {
            player.sendMessage(Lang.INSUFFICIENT_PERMISSION.asColoredString(player)
                    .replace("%permission%", PermissionUtil.Permission.SETTINGS_MENU.get()));
            return;
        }

        final User user = UserHandler.getUser(player.getUniqueId());
        if (user == null) {
            player.sendMessage(Lang.LOADING.asColoredString(player));
            return;
        }

        final Inventory settings = Bukkit.createInventory(
                SETTINGS_MENU_HOLDER,
                Config.SETTINGS_MENU_SIZE.asInt(),
                Lang.SETTINGS_TITLE.asColoredString(player));

        if (Config.FILL_BACKGROUND_ENABLED.asBoolean()) {
            for (int i = 0; i < Config.SETTINGS_MENU_SIZE.asInt(); i++)
                settings.setItem(i, backgroundItem);
        }

        setItemSafely(settings, Config.SETTINGS_BACK_POSITION.asSlot(settings.getSize()), ItemBuilder.from(Config.SETTINGS_BACK_ITEM.asAnItem())
                .setItemFlags(ItemFlag.values())
                .setName(Lang.BACK.asColoredString(player))
                .build());

        setItemSafely(settings, Config.JOIN_NOTIFICATION_POSITION.asSlot(settings.getSize()), ItemBuilder.from(
                        PermissionUtil.hasPermission(player, PermissionUtil.Permission.JOIN_NOTIFICATION_SETTING)
                                ? (user.hasSettingEnabled(Setting.JOIN_NOTIFICATION) ? Config.SETTINGS_JOIN_NOTIFICATION_ENABLED_ITEM.asAnItem() : Config.SETTINGS_JOIN_NOTIFICATION_DISABLED_ITEM.asAnItem())
                                : new ItemStack(Material.BARRIER))
                .setName(
                        PermissionUtil.hasPermission(player, PermissionUtil.Permission.JOIN_NOTIFICATION_SETTING)
                                ? Lang.JOIN_NOTIFICATION_DISPLAY_NAME.asColoredString(player)
                                : Lang.NO_PERMISSION_SETTING_DISPLAY_NAME.asColoredString(player).replace("%settingType%", Lang.JOIN_NOTIFICATION_SETTING_NAME.asColoredString(player))
                )
                .setGlow(PermissionUtil.hasPermission(player, PermissionUtil.Permission.JOIN_NOTIFICATION_SETTING) && user.hasSettingEnabled(Setting.JOIN_NOTIFICATION))
                .setItemFlags(ItemFlag.values())
                .setLore(
                        PermissionUtil.hasPermission(player, PermissionUtil.Permission.JOIN_NOTIFICATION_SETTING)
                                ? user.hasSettingEnabled(Setting.JOIN_NOTIFICATION)
                                ? Lang.JOIN_NOTIFICATION_ENABLED_LORE.asReplacedList(Collections.emptyMap())
                                : Lang.JOIN_NOTIFICATION_DISABLED_LORE.asReplacedList(Collections.emptyMap())
                                : Lang.NO_PERMISSION_SETTING_LORE.asReplacedList(new HashMap<String, String>() {{
                            put("%permission%", PermissionUtil.Permission.JOIN_NOTIFICATION_SETTING.get());
                        }})
                ).build()
        );

        setItemSafely(settings, Config.AUTO_CLAIM_REWARDS_POSITION.asSlot(settings.getSize()), ItemBuilder.from(
                        PermissionUtil.hasPermission(player, PermissionUtil.Permission.AUTO_CLAIM_SETTING)
                                ? (user.hasSettingEnabled(Setting.AUTO_CLAIM) ? Config.SETTINGS_AUTO_CLAIM_ENABLED_ITEM.asAnItem() : Config.SETTINGS_AUTO_CLAIM_DISABLED_ITEM.asAnItem())
                                : new ItemStack(Material.BARRIER))
                .setName(PermissionUtil.hasPermission(player, PermissionUtil.Permission.AUTO_CLAIM_SETTING)
                        ? Lang.AUTO_CLAIM_DISPLAY_NAME.asColoredString(player)
                        : Lang.NO_PERMISSION_SETTING_DISPLAY_NAME.asColoredString(player).replace("%settingType%", Lang.JOIN_AUTO_CLAIM_SETTING_NAME.asColoredString(player)))
                .setGlow(PermissionUtil.hasPermission(player, PermissionUtil.Permission.AUTO_CLAIM_SETTING) && user.hasSettingEnabled(Setting.AUTO_CLAIM))
                .setItemFlags(ItemFlag.values())
                .setLore(
                        PermissionUtil.hasPermission(player, PermissionUtil.Permission.AUTO_CLAIM_SETTING)
                                ? user.hasSettingEnabled(Setting.AUTO_CLAIM)
                                ? Lang.AUTO_CLAIM_ENABLED_LORE.asReplacedList(Collections.emptyMap())
                                : Lang.AUTO_CLAIM_DISABLED_LORE.asReplacedList(Collections.emptyMap())
                                : Lang.NO_PERMISSION_SETTING_LORE.asReplacedList(new HashMap<String, String>() {{
                            put("%permission%", PermissionUtil.Permission.AUTO_CLAIM_SETTING.get());
                        }})
                ).build()
        );

        player.openInventory(settings);
    }

    @EventHandler
    public void onInventoryClick(final InventoryClickEvent event) {
        if (!(event.getInventory().getHolder() instanceof MenuManager.RewardsInventoryHolder)) return;

        // Cancel before anything else, otherwise clicks on empty slots (and shift
        // clicks from the player inventory) can move items into the menu.
        event.setCancelled(true);

        if (event.getClickedInventory() != event.getView().getTopInventory()) return;
        if (event.getCurrentItem() == null) return;

        final Player player = (Player) event.getWhoClicked();
        // Raw slots, otherwise the player inventory shares the numbering of the menu.
        int slot = event.getRawSlot();
        if (Config.DAILY_POSITIONS.asIntegerList().contains(slot)) {
            new ClaimAction(player).preCheck(player, RewardType.DAILY);
        } else if (Config.WEEKLY_POSITIONS.asIntegerList().contains(slot)) {
            new ClaimAction(player).preCheck(player, RewardType.WEEKLY);
        } else if (Config.MONTHLY_POSITIONS.asIntegerList().contains(slot)) {
            new ClaimAction(player).preCheck(player, RewardType.MONTHLY);
        } else if (slot == Config.SETTINGS_POSITION.asSlot(event.getView().getTopInventory().getSize()) && Config.SETTINGS_ENABLED_IN_MENU.asBoolean()) {
            DailyRewardsPlugin.getMenuManager().openSettings(player);
        }
    }

    @EventHandler
    public void inventoryClick(final InventoryClickEvent event) {
        if (!(event.getInventory().getHolder() instanceof MenuManager.RewardSettingsInventoryHolder)) {
            return;
        }

        event.setCancelled(true);

        if (event.getClickedInventory() != event.getView().getTopInventory()) {
            return;
        }

        if (event.getCurrentItem() == null) {
            return;
        }

        final User user = UserHandler.getUser(event.getWhoClicked().getUniqueId());
        if (user == null) {
            return;
        }

        final Player player = user.getPlayer();

        int slot = event.getRawSlot();
        if (slot == Config.JOIN_NOTIFICATION_POSITION.asSlot(event.getView().getTopInventory().getSize())) {
            if (!PermissionUtil.hasPermission(player, PermissionUtil.Permission.JOIN_NOTIFICATION_SETTING)) {
                player.sendMessage(Lang.INSUFFICIENT_PERMISSION.asColoredString(player)
                        .replace("%permission%", PermissionUtil.Permission.JOIN_NOTIFICATION_SETTING.get()));
                return;
            }

            user.toggleSetting(Setting.JOIN_NOTIFICATION, !user.hasSettingEnabled(Setting.JOIN_NOTIFICATION));

            DailyRewardsPlugin.getMenuManager().openSettings(user.getPlayer());
        } else if (slot == Config.AUTO_CLAIM_REWARDS_POSITION.asSlot(event.getView().getTopInventory().getSize())) {
            if (!PermissionUtil.hasPermission(player, PermissionUtil.Permission.AUTO_CLAIM_SETTING)) {
                player.sendMessage(Lang.INSUFFICIENT_PERMISSION.asColoredString(player)
                        .replace("%permission%", PermissionUtil.Permission.AUTO_CLAIM_SETTING.get()));
                return;
            }

            user.toggleSetting(Setting.AUTO_CLAIM, !user.hasSettingEnabled(Setting.AUTO_CLAIM));

            DailyRewardsPlugin.getMenuManager().openSettings(user.getPlayer());
        } else if (slot == Config.SETTINGS_BACK_POSITION.asSlot(event.getView().getTopInventory().getSize())) {
            DailyRewardsPlugin.getMenuManager().openRewardsMenu(user.getPlayer(), false);
        }
    }

    @EventHandler
    public void onInventoryDrag(final InventoryDragEvent event) {
        final InventoryHolder holder = event.getInventory().getHolder();
        if (!(holder instanceof MenuManager.RewardsInventoryHolder)
                && !(holder instanceof MenuManager.RewardSettingsInventoryHolder)) {
            return;
        }

        final int menuSize = event.getView().getTopInventory().getSize();
        if (event.getRawSlots().stream().anyMatch(rawSlot -> rawSlot < menuSize)) {
            event.setCancelled(true);
        }
    }

    public void loadBackgroundFiller() {
        ItemBuilder.ItemBuilderBuilder backgroundItemBuilder = ItemBuilder.from(Config.BACKGROUND_ITEM.asAnItem());

        if (backgroundItemBuilder.getType() != Material.AIR) {
            backgroundItemBuilder.setName(" ");
        }

        backgroundItem = backgroundItemBuilder.build();
    }

    public static class RewardSettingsInventoryHolder implements InventoryHolder {

        @Override
        public Inventory getInventory() {
            return null;
        }
    }

    public static class RewardsInventoryHolder implements InventoryHolder {
        @Override
        public Inventory getInventory() {
            return null;
        }
    }
}
