package eu.athelion.dailyrewards.data;

import eu.athelion.dailyrewards.DailyRewardsPlugin;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.*;

public class PlayerData extends YamlConfiguration {

	private static final Map<UUID, PlayerData> configurations = new HashMap<>();
	private static final File userDataFolder = new File(DailyRewardsPlugin.get().getDataFolder(), "userdata");

	private final UUID uuid;
	private final File file;

	public PlayerData(UUID uniqueId) {
		super();
		this.uuid = uniqueId;
		this.file = new File(userDataFolder, String.format("%s.yml", uniqueId));
		if (file.exists()) this.reload();
	}

	public static PlayerData getConfig(UUID uniqueId) {
		synchronized (configurations) {
			if (configurations.containsKey(uniqueId)) return configurations.get(uniqueId);
			final PlayerData dataConfig = new PlayerData(uniqueId);

			configurations.put(uniqueId, dataConfig);
			return dataConfig;
		}
	}

	/**
	 * Player data files, or an empty list when nothing has been saved yet.
	 * listFiles returns null for a missing folder, which used to blow up the import.
	 */
	public static List<File> getFiles() {
		final File[] files = userDataFolder.listFiles((dir, name) -> name.endsWith(".yml"));
		return files == null ? Collections.emptyList() : Arrays.asList(files);
	}

	public static void removeConfigs() {
		synchronized (configurations) {
			configurations.clear();
		}
	}

	/**
	 * Drops the cached file of a player who left. Every change is saved right away,
	 * so nothing is lost; the cache used to keep every player since the start.
	 */
	public static void unload(UUID uniqueId) {
		synchronized (configurations) {
			configurations.remove(uniqueId);
		}
	}

	/**
	 * Reads a player's file without caching it, for one-off bulk reads like the import.
	 */
	public static PlayerData read(UUID uniqueId) {
		synchronized (configurations) {
			final PlayerData cached = configurations.get(uniqueId);
			if (cached != null) return cached;
		}
		return new PlayerData(uniqueId);
	}

	private void reload() {
		synchronized (this) {
			try {
				this.load(file);
			} catch (IOException | InvalidConfigurationException e) {
				throw new RuntimeException("Cannot load player data from " + file, e);
			}
        }
	}


	public void save() {
		synchronized (this) {
			try {
				this.save(file);
			} catch (IOException e) {
				throw new RuntimeException("Cannot save player data to " + file, e);
			}
		}
	}

	public void discard(boolean save) {
		if (save) this.save();
		synchronized (configurations) {
			configurations.remove(uuid);
		}
	}

	public void discard() {
		this.discard(false);
	}
}