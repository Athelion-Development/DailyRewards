package eu.athelion.dailyrewards.configuration.file;

import eu.athelion.dailyrewards.DailyRewardsPlugin;
import eu.athelion.dailyrewards.configuration.ColorTextModifier;
import eu.athelion.dailyrewards.configuration.PlaceholderColorTextModifier;
import eu.athelion.dailyrewards.configuration.TextModifier;
import eu.athelion.dailyrewards.configuration.YamlFile;
import eu.athelion.dailyrewards.hook.HookManager;
import eu.athelion.dailyrewards.util.TextUtil;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

public enum Lang {
	PREFIX,
	BACK,
	LOADING,
	AVAILABLE,
	UNKNOWN_COMMAND,
	COMMAND_USAGE,
	INCOMPLETE_REWARD_RESET,
	REWARD_RESET,
	UNAVAILABLE_PLAYER,
	UNAVAILABLE_SETTING,
	REWARD_DISABLED,
	CLAIMED_FOR_OTHER,
	CLAIM_FOR_OTHER_FAILED,
	SETTING_ENABLED,
	SETTING_DISABLED,
	CLICK_TO_PERFORM,
	INSUFFICIENT_PERMISSION,

	CLAIM_COMMAND_DESCRIPTION,
	RESET_COMMAND_DESCRIPTION,
	SETTINGS_COMMAND_DESCRIPTION,
	TOGGLE_COMMAND_DESCRIPTION,
	RELOAD_COMMAND_DESCRIPTION,
	IMPORT_COMMAND_DESCRIPTION,
	HELP_COMMAND_DESCRIPTION,

	REWARDS_ARE_NOT_SET,
	RELOAD_MSG,
	MENU_TITLE,
	SETTINGS_TITLE,
	SETTINGS_DISPLAY_NAME,
	AUTO_CLAIM_FAILED,
	AUTO_CLAIM_FAILED_HOVER_TEXT,
	AUTO_CLAIM_FAILED_HOVER_TEXT_LIST_FORMAT,
	JOIN_AUTO_CLAIM_NOTIFICATION,
	JOIN_NOTIFICATION_SETTING_NAME,
	JOIN_AUTO_CLAIM_SETTING_NAME,
	NO_PERMISSION_SETTING_DISPLAY_NAME,
	NO_PERMISSION_SETTING_LORE,
	JOIN_NOTIFICATION_DISPLAY_NAME,
	JOIN_NOTIFICATION_ENABLED_LORE,
	JOIN_NOTIFICATION_DISABLED_LORE,
	AUTO_CLAIM_DISPLAY_NAME,
	AUTO_CLAIM_ENABLED_LORE,
	AUTO_CLAIM_DISABLED_LORE,
	JOIN_HOVER_MESSAGE,
	JOIN_NOTIFICATION,
	COOLDOWN_MESSAGE,
	CLAIMING_IN_DISABLED_WORLD,
	NOT_ENOUGH_REQUIRED_TIME_TO_CLAIM,
	LOCATED_IN_RESTRICTED_WORLD,
	INSUFFICIENT_PLAY_TIME,
	INSUFFICIENT_PERMISSIONS,
	NOT_ENOUGH_FREE_INVENTORY_SLOTS,
	UNAVAILABLE_REWARD,

	DAILY_NAME,
	DAILY_TITLE,
	DAILY_SUBTITLE,
	DAILY_COLLECTED,
	DAILY_PREMIUM_COLLECTED,
	DAILY_DISPLAYNAME_AVAILABLE,
	DAILY_AVAILABLE_LORE,
	DAILY_AVAILABLE_PREMIUM_LORE,
	DAILY_PREMIUM_DISPLAYNAME_AVAILABLE,
	DAILY_DISPLAYNAME_UNAVAILABLE,
	DAILY_PREMIUM_DISPLAYNAME_UNAVAILABLE,

	DAILY_UNAVAILABLE_LORE,
	DAILY_UNAVAILABLE_PREMIUM_LORE,

	WEEKLY_NAME,
	WEEKLY_TITLE,
	WEEKLY_SUBTITLE,
	WEEKLY_COLLECTED,
	WEEKLY_PREMIUM_COLLECTED,
	WEEKLY_DISPLAYNAME_AVAILABLE,
	WEEKLY_PREMIUM_DISPLAYNAME_AVAILABLE,

	WEEKLY_AVAILABLE_LORE,
	WEEKLY_AVAILABLE_PREMIUM_LORE,
	WEEKLY_DISPLAYNAME_UNAVAILABLE,
	WEEKLY_PREMIUM_DISPLAYNAME_UNAVAILABLE,

	WEEKLY_UNAVAILABLE_LORE,
	WEEKLY_UNAVAILABLE_PREMIUM_LORE,

	MONTHLY_NAME,
	MONTHLY_TITLE,
	MONTHLY_SUBTITLE,
	MONTHLY_COLLECTED,
	MONTHLY_PREMIUM_COLLECTED,
	MONTHLY_DISPLAYNAME_AVAILABLE,
	MONTHLY_PREMIUM_DISPLAYNAME_AVAILABLE,

	MONTHLY_AVAILABLE_LORE,
	MONTHLY_AVAILABLE_PREMIUM_LORE,
	MONTHLY_DISPLAYNAME_UNAVAILABLE,
	MONTHLY_PREMIUM_DISPLAYNAME_UNAVAILABLE,
	MONTHLY_UNAVAILABLE_LORE,
	MONTHLY_UNAVAILABLE_PREMIUM_LORE,
	FULL_INVENTORY_MESSAGE;

	// Replaced as a whole on reload, see Config.
	private static volatile Map<String, String> messages = new HashMap<>();
	private static volatile Map<String, String> listsStoredAsStrings = new HashMap<>();

	private static TextModifier textModifier;

	private String getName() {
		return this.name();
	}

	public static void reload(Config language) {
		final DailyRewardsPlugin plugin = DailyRewardsPlugin.get();

		String filePath = "lang/" + language.asString() + ".yml";
		boolean bundled = isBundled(filePath);
		if (!bundled && !new File(plugin.getDataFolder(), filePath).exists()) {
			plugin.getLogger().warning("Language file " + filePath + " does not exist, using English instead.");
			filePath = "lang/English.yml";
			bundled = true;
		}

		// Only bundled languages have a template to update from (and to recreate a
		// deleted file from). Updating a custom language threw on the missing
		// resource and the plugin failed to enable.
		YamlFile langYamlFile = new YamlFile(filePath, plugin.getDataFolder(),
				bundled ? YamlFile.UpdateMethod.EVERYTIME : YamlFile.UpdateMethod.NEVER);

		final boolean usePlaceholderApi = HookManager.isHookEnabled(HookManager.getPlaceholderApiHook());
		if (usePlaceholderApi && !(textModifier instanceof PlaceholderColorTextModifier)) {
			plugin.getLogger().info("Using PAPI text modifier");
		}
		textModifier = usePlaceholderApi ? new PlaceholderColorTextModifier() : new ColorTextModifier();

		final Map<String, String> loadedMessages = new HashMap<>();
		final Map<String, String> loadedLists = new HashMap<>();

		// English first, the chosen language on top of it. A custom language file
		// is never updated, so messages added since it was written are missing
		// there: texts showed "Not found" and a missing lore kept the menu from
		// opening.
		read(bundledEnglish(), loadedMessages, loadedLists);

		final ConfigurationSection langSection = langYamlFile.reload()
				? langYamlFile.getConfiguration().getConfigurationSection("lang")
				: null;
		if (langSection == null) {
			plugin.getLogger().warning("Language file " + langYamlFile.getFilePath() + " has no valid 'lang' section, using English instead.");
		} else {
			read(langSection, loadedMessages, loadedLists);
		}

		// Resolved before the other messages, wherever the prefix sits in the file.
		final String prefix = textModifier.modifyText(null, loadedMessages.get(PREFIX.getName()));
		loadedMessages.replaceAll((key, message) -> message.replace("%prefix%", prefix));

		messages = loadedMessages;
		listsStoredAsStrings = loadedLists;
	}

	private static void read(ConfigurationSection section, Map<String, String> messages, Map<String, String> lists) {
		if (section == null) return;

		for (String key : section.getKeys(false)) {
			final String editedKey = key.toUpperCase(Locale.ENGLISH).replace("-", "_");
			if (section.isList(key)) {
				lists.put(editedKey, String.join("ᴪ", section.getStringList(key)));
				messages.remove(editedKey);
			} else {
				final String message = section.getString(key);
				if (message == null) continue;
				messages.put(editedKey, message);
				lists.remove(editedKey);
			}
		}
	}

	private static ConfigurationSection bundledEnglish() {
		try (InputStream in = DailyRewardsPlugin.get().getResource("lang/English.yml")) {
			if (in == null) return null;
			return YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8))
					.getConfigurationSection("lang");
		} catch (IOException e) {
			return null;
		}
	}

	private static boolean isBundled(String resourcePath) {
		try (InputStream in = DailyRewardsPlugin.get().getResource(resourcePath)) {
			return in != null;
		} catch (IOException e) {
			return false;
		}
	}

	public List<String> asReplacedList(final Map<String, String> definitions) {
		return TextUtil.colorize(TextUtil.replaceListAsString(listsStoredAsStrings.get(getName()), definitions));
	}

	public String asColoredString() {
		return textModifier.modifyText(null, messages.get(getName()));
	}

	public String asColoredString(Player player) {
		return textModifier.modifyText(player, messages.get(getName()));
	}

	public String asReplacedString(Player player, Map<String, String> definitions) {
		return textModifier.modifyText(player, TextUtil.replaceString(messages.get(getName()), definitions));
	}
}