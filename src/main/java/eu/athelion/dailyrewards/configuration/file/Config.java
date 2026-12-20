package eu.athelion.dailyrewards.configuration.file;

import com.cryptomorin.xseries.XMaterial;
import com.cryptomorin.xseries.profiles.builder.XSkull;
import com.cryptomorin.xseries.profiles.objects.Profileable;
import eu.athelion.dailyrewards.DailyRewardsPlugin;
import eu.athelion.dailyrewards.configuration.YamlFile;
import eu.athelion.dailyrewards.hook.HookManager;
import eu.athelion.dailyrewards.util.TextUtil;
import io.th0rgal.oraxen.api.OraxenItems;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.logging.Level;
import java.util.stream.Collectors;

public enum Config {
    LANGUAGE,
    MENU_SIZE,
    MENU_OPENING_SOUND,
    SETTINGS_MENU_SIZE,
    FILL_BACKGROUND_ENABLED,
    BACKGROUND_ITEM,
    OPEN_MENU_AFTER_CLAIMING,
    HELP_MESSAGE_FORMAT,
    HELP_HEADER,
    HELP_FOOTER,
    JOIN_NOTIFICATION_BY_DEFAULT,
    JOIN_NOTIFICATION_COMMAND,
    ANNOUNCE_ENABLED,
    JOIN_NOTIFICATION_DELAY,
    JOIN_AUTO_CLAIM_DELAY,
    UNAVAILABLE_REWARD_SOUND,
    AUTO_CLAIM_REWARDS_ON_JOIN_BY_DEFAULT,
    AUTO_CLAIM_REWARDS_POSITION,
    JOIN_NOTIFICATION_POSITION,
    JOIN_NOTIFICATION_SOUND,
    DISABLED_WORLDS,
    FIRST_TIME_JOIN_REQUIRED_PLAY_TIME,

    SETTINGS_ENABLED_IN_MENU,
    SETTINGS_POSITION,
    SETTINGS_ITEM,
    SETTINGS_JOIN_NOTIFICATION_ENABLED_ITEM,
    SETTINGS_JOIN_NOTIFICATION_DISABLED_ITEM,
    SETTINGS_AUTO_CLAIM_ENABLED_ITEM,
    SETTINGS_AUTO_CLAIM_DISABLED_ITEM,
    SETTINGS_BACK_ITEM,
    SETTINGS_BACK_POSITION,

    BACKEND,
    MYSQL_IP,
    MYSQL_PORT,
    MYSQL_DATABASE_NAME,
    MYSQL_USERNAME,
    MYSQL_PASSWORD,
    UPDATE_CHECKER,
    MYSQL_POOL_SETTINGS_MAXIMUM_POOL_SIZE,
    MYSQL_POOL_SETTINGS_MINIMUM_IDLE,
    MYSQL_POOL_SETTINGS_MAXIMUM_LIFETIME,
    MYSQL_POOL_SETTINGS_CONNECTION_TIMEOUT,

    MYSQL_PROPERTIES,

    DAILY_ENABLED,
    DAILY_COOLDOWN,
    DAILY_COOLDOWN_FORMAT,
    DAILY_AVAILABLE_AFTER_FIRST_JOIN,
    DAILY_PLACEHOLDER,
    DAILY_POSITIONS,
    DAILY_SOUND,
    DAILY_AVAILABLE_ITEM,
    DAILY_UNAVAILABLE_ITEM,
    DAILY_REWARDS,
    DAILY_PREMIUM_REWARDS,

    WEEKLY_ENABLED,
    WEEKLY_COOLDOWN,
    WEEKLY_COOLDOWN_FORMAT,
    WEEKLY_AVAILABLE_AFTER_FIRST_JOIN,
    WEEKLY_PLACEHOLDER,
    WEEKLY_AVAILABLE_ITEM,
    WEEKLY_UNAVAILABLE_ITEM,
    WEEKLY_POSITIONS,
    WEEKLY_SOUND,
    WEEKLY_REWARDS,
    WEEKLY_PREMIUM_REWARDS,

    MONTHLY_ENABLED,
    MONTHLY_COOLDOWN,
    MONTHLY_COOLDOWN_FORMAT,
    MONTHLY_AVAILABLE_AFTER_FIRST_JOIN,
    MONTHLY_PLACEHOLDER,
    MONTHLY_AVAILABLE_ITEM,
    MONTHLY_UNAVAILABLE_ITEM,
    MONTHLY_POSITIONS,
    MONTHLY_SOUND,
    MONTHLY_REWARDS,
    MONTHLY_PREMIUM_REWARDS,
    CHECK_FOR_FULL_INVENTORY;

    // mysql-properties holds whatever driver properties the admin needs (useSSL,
    // allowPublicKeyRetrieval, ...). The updater deleted all but the two bundled
    // ones on every start, before the pool was even created.
    private static final YamlFile configYamlFile = new YamlFile("config.yml",
            DailyRewardsPlugin.get().getDataFolder(), YamlFile.UpdateMethod.EVERYTIME,
            Collections.singletonList("config.mysql-properties"));
    // Replaced as a whole on reload and never modified afterwards: the storage
    // thread reads them while the main thread reloads, and values removed from
    // config.yml must not survive from the previous load.
    private static volatile Map<String, String> strings = new HashMap<>();
    private static volatile Map<String, List<String>> lists = new HashMap<>();
    private static volatile Map<String, ItemStack> items = new HashMap<>();

    // Read with asInt()/asLong() all over the plugin, also in the middle of a
    // claim and while loading a joining player.
    private static final Config[] WHOLE_NUMBERS = {
            JOIN_NOTIFICATION_DELAY, JOIN_AUTO_CLAIM_DELAY, FIRST_TIME_JOIN_REQUIRED_PLAY_TIME,
            DAILY_COOLDOWN, WEEKLY_COOLDOWN, MONTHLY_COOLDOWN,
            MYSQL_POOL_SETTINGS_MAXIMUM_POOL_SIZE, MYSQL_POOL_SETTINGS_MINIMUM_IDLE,
            MYSQL_POOL_SETTINGS_MAXIMUM_LIFETIME, MYSQL_POOL_SETTINGS_CONNECTION_TIMEOUT
    };

    private String getName() {
        return this.name();
    }

    /**
     * @return false when config.yml could not be read on a reload; the previous
     *         configuration stays in use then
     * @throws IllegalStateException when it cannot be read on startup. Running on
     *         defaults instead would silently switch a MySQL server to file storage.
     */
    public static boolean reload() {
        final boolean readable = configYamlFile.reload();
        final ConfigurationSection configSection = readable
                ? configYamlFile.getConfiguration().getConfigurationSection("config")
                : null;

        if (configSection == null) {
            final String problem = readable
                    ? "config.yml has no 'config' section"
                    : "config.yml is not valid YAML (see the error above)";
            if (strings.isEmpty()) {
                throw new IllegalStateException(problem + ". Fix the file and restart the server.");
            }
            DailyRewardsPlugin.get().getLogger().severe(problem + ", the previous configuration stays in use.");
            return false;
        }

        final Map<String, String> loadedStrings = new HashMap<>();
        final Map<String, List<String>> loadedLists = new HashMap<>();
        for (String key : configSection.getKeys(false)) {
            String editedKey = key.toUpperCase(Locale.ENGLISH).replace("-", "_");
            if (configSection.isList(key)) {
                loadedLists.put(editedKey, configSection.getStringList(key));
            } else
                loadedStrings.put(editedKey, configSection.getString(key));
        }

        normalizeWholeNumbers(loadedStrings);
        normalizeInventorySize(loadedStrings, MENU_SIZE);
        normalizeInventorySize(loadedStrings, SETTINGS_MENU_SIZE);

        strings = loadedStrings;
        lists = loadedLists;
        items = loadItems(loadedStrings);
        warnAboutInvalidPositions();

        Lang.reload(LANGUAGE);
        return true;
    }

    /**
     * A number that is misspelled, negative or missing used to throw wherever it
     * was read: an invalid cooldown failed every claim and kept joining players
     * stuck on "loading". The value from the bundled config.yml is used instead.
     */
    private static void normalizeWholeNumbers(Map<String, String> loaded) {
        ConfigurationSection defaults = null;

        for (Config config : WHOLE_NUMBERS) {
            final String raw = loaded.get(config.getName());
            final Integer parsed = parseInteger(raw);
            if (parsed != null && parsed >= 0) {
                loaded.put(config.getName(), String.valueOf(parsed));
                continue;
            }

            if (defaults == null) defaults = bundledDefaults();
            final Integer bundled = defaults == null ? null : parseInteger(defaults.getString(configKey(config)));
            final int fallback = bundled == null ? 0 : bundled;

            DailyRewardsPlugin.get().getLogger().warning(String.format(
                    "%s must be a whole number of 0 or more but is '%s', using %d.", configKey(config), raw, fallback));
            loaded.put(config.getName(), String.valueOf(fallback));
        }
    }

    private static ConfigurationSection bundledDefaults() {
        try (InputStream in = DailyRewardsPlugin.get().getResource("config.yml")) {
            if (in == null) return null;
            return YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8))
                    .getConfigurationSection("config");
        } catch (IOException ex) {
            return null;
        }
    }

    /**
     * Inventories need 9 to 54 slots in steps of 9, anything else made opening the
     * menu throw. Rounds up to the next valid size.
     */
    private static void normalizeInventorySize(Map<String, String> loaded, Config config) {
        final String raw = loaded.get(config.getName());
        int size;
        try {
            size = Integer.parseInt(raw.trim());
        } catch (NullPointerException | NumberFormatException ex) {
            size = 45;
        }

        int normalized = Math.max(9, Math.min(54, ((size + 8) / 9) * 9));
        if (String.valueOf(normalized).equals(raw)) return;

        DailyRewardsPlugin.get().getLogger().warning(String.format(
                "%s must be 9, 18, 27, 36, 45 or 54 but is '%s', using %d.", configKey(config), raw, normalized));
        loaded.put(config.getName(), String.valueOf(normalized));
    }

    /**
     * Slots outside the menu are skipped when the menu is built, this only tells
     * the admin about them once instead of failing in front of the player.
     */
    private static void warnAboutInvalidPositions() {
        final int menuSize = MENU_SIZE.asInt();
        final int settingsSize = SETTINGS_MENU_SIZE.asInt();

        for (Config positions : new Config[]{DAILY_POSITIONS, WEEKLY_POSITIONS, MONTHLY_POSITIONS}) {
            final List<String> slots = lists.get(positions.getName());
            if (slots == null) continue;
            for (String slot : slots) {
                warnIfInvalidSlot(positions, slot, menuSize);
            }
        }

        warnIfInvalidSlot(SETTINGS_POSITION, strings.get(SETTINGS_POSITION.getName()), menuSize);
        for (Config position : new Config[]{JOIN_NOTIFICATION_POSITION, AUTO_CLAIM_REWARDS_POSITION, SETTINGS_BACK_POSITION}) {
            warnIfInvalidSlot(position, strings.get(position.getName()), settingsSize);
        }
    }

    private static void warnIfInvalidSlot(Config config, String slot, int inventorySize) {
        final Integer parsed = parseInteger(slot);
        if (parsed != null && parsed >= 0 && parsed < inventorySize) return;

        DailyRewardsPlugin.get().getLogger().warning(String.format(
                "%s contains slot '%s', which is not between 0 and %d. It is ignored.",
                configKey(config), slot, inventorySize - 1));
    }

    private static String configKey(Config config) {
        return config.name().toLowerCase(Locale.ENGLISH).replace('_', '-');
    }

    private static Integer parseInteger(String value) {
        if (value == null) return null;
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static Map<String, ItemStack> loadItems(Map<String, String> loaded) {
        final Map<String, ItemStack> items = new HashMap<>();
        Arrays.stream(values()).map(Enum::name).filter(valueName -> valueName.endsWith("ITEM")).forEach(valueItemName -> {
            String itemName = loaded.get(valueItemName);
            if (itemName == null || itemName.trim().isEmpty()) {
                DailyRewardsPlugin.get().getLogger().warning(valueItemName.toLowerCase(Locale.ENGLISH).replace('_', '-')
                        + " is not set, using stone instead.");
                items.put(valueItemName, XMaterial.STONE.parseItem());
                return;
            }

            if (itemName.length() > 64) {
                items.put(valueItemName, createHead(valueItemName, itemName));
            } else if (itemName.startsWith("CustomModel")) {
                items.put(valueItemName, parseCustomModelItem(valueItemName, itemName));
            } else if (HookManager.getItemsAdderHook().isOn() && HookManager.getItemsAdderHook().hasItem(itemName)) {
                items.put(valueItemName, Objects.requireNonNull(HookManager.getItemsAdderHook().getItem(itemName)));
            } else if (HookManager.getOraxenHook().isOn() && OraxenItems.exists(itemName)) {
                items.put(valueItemName, OraxenItems.getItemById(itemName).build());
            } else {
                items.put(valueItemName, XMaterial.matchXMaterial(itemName.toUpperCase(Locale.ENGLISH)).orElse(XMaterial.STONE).parseItem());
            }
        });
        return items;
    }

    /**
     * A head from a base64 texture value (a textures.minecraft.net URL works too).
     * XSkull follows the server internals across versions; SkullCreator, used here
     * before, stopped working when GameProfile became a record and took the whole
     * reload down with it. A texture that cannot be applied must never do that, so
     * it falls back to a plain head.
     */
    private static ItemStack createHead(String configName, String texture) {
        try {
            final ItemStack head = XSkull.createItem().profile(Profileable.detect(texture.trim())).apply();
            if (head != null) return head;
        } catch (RuntimeException | LinkageError ex) {
            // LinkageError: the server's profile classes changed in a way XSkull does not know yet.
            DailyRewardsPlugin.get().getLogger().log(Level.WARNING,
                    configKey(valueOf(configName)) + " has a head texture that could not be applied, using a plain head instead.", ex);
        }

        final ItemStack plainHead = XMaterial.PLAYER_HEAD.parseItem();
        return plainHead != null ? plainHead : XMaterial.STONE.parseItem();
    }

    /**
     * CustomModel[MATERIAL]{data}. Custom model data only exists from 1.14, on older
     * servers the plain material is used instead of failing the whole reload.
     */
    private static ItemStack parseCustomModelItem(String configName, String value) {
        final String key = configName.toLowerCase(Locale.ENGLISH).replace('_', '-');
        final Optional<String> materialName = TextUtil.getPlaceholders(value, "[").stream().findFirst();
        final Optional<String> modelData = TextUtil.getPlaceholders(value, "{").stream().findFirst();

        final Optional<XMaterial> material = materialName
                .map(name -> name.replace("[", "").replace("]", "").trim())
                .flatMap(XMaterial::matchXMaterial);
        if (!material.isPresent() || material.get().parseItem() == null) {
            DailyRewardsPlugin.get().getLogger().warning(key + " has an invalid material in '" + value + "', using stone instead.");
            return XMaterial.STONE.parseItem();
        }

        final ItemStack itemStack = material.get().parseItem();
        final Integer data = modelData.map(raw -> parseInteger(raw.replace("{", "").replace("}", ""))).orElse(null);
        if (data == null) {
            DailyRewardsPlugin.get().getLogger().warning(key + " has invalid custom model data in '" + value + "', it is ignored.");
            return itemStack;
        }

        try {
            final ItemMeta meta = itemStack.getItemMeta();
            meta.setCustomModelData(data);
            itemStack.setItemMeta(meta);
        } catch (NoSuchMethodError ex) {
            DailyRewardsPlugin.get().getLogger().warning(key + " uses custom model data, which needs 1.14 or newer. It is ignored.");
        }
        return itemStack;
    }

    public Map<String, String> asStringMap() {
        Map<String, String> map = new HashMap<>();
        // reload() keeps a section only as its toString(), which used to be looked
        // up here as a path, so the section was never found. Read it from the file.
        ConfigurationSection section = configYamlFile.getConfiguration()
                .getConfigurationSection("config." + name().toLowerCase(Locale.ENGLISH).replace('_', '-'));
        if (section == null) return map;
        for (String key : section.getKeys(false)) {
            // Kept as written, these are names like useUnicode that are case-sensitive.
            map.put(key, section.getString(key));
        }
        return map;
    }

    public List<String> asReplacedList() {
        return lists.get(getName());
    }

    public String asString() {
        return strings.get(getName());
    }

    /**
     * Returns a copy, callers (ItemBuilder) modify the item they get. Handing out the
     * cached instance let menus overwrite each other's names and lore (concurrently
     * on Folia) and setGlow(false) stripped configured enchantments for good.
     */
    public ItemStack asAnItem() {
        final ItemStack item = items.get(getName());
        return item == null ? null : item.clone();
    }

    public String asUppercase() {
        return this.asString().toUpperCase(Locale.ENGLISH);
    }

    public boolean asBoolean() {
        return Boolean.parseBoolean(asString());
    }

    public long asLong() {
        return Long.parseLong(asString());
    }

    public int asInt() {
        return Integer.parseInt(asString());
    }

    /**
     * The configured slot, or -1 when it is not a number or lies outside an
     * inventory of the given size. Reload warns that such a slot is ignored, so
     * using it must not throw: a negative or misspelled position used to keep the
     * menu from opening.
     */
    public int asSlot(int inventorySize) {
        final Integer slot = parseInteger(asString());
        return slot != null && slot >= 0 && slot < inventorySize ? slot : -1;
    }

    /**
     * Entries that are not numbers are skipped, reload already warned about them.
     */
    public List<Integer> asIntegerList() {
        final List<String> list = asReplacedList();
        if (list == null) return new ArrayList<>();
        return list.stream().map(Config::parseInteger).filter(Objects::nonNull).collect(Collectors.toList());
    }
}
