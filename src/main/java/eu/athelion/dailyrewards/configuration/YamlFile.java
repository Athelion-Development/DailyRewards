package eu.athelion.dailyrewards.configuration;

import com.tchristofferson.configupdater.ConfigUpdater;
import eu.athelion.dailyrewards.DailyRewardsPlugin;
import org.bukkit.Bukkit;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.logging.Level;

public class YamlFile {

	private final File file;
	private final UpdateMethod updateMethod;
	private final String filePath;
	private final YamlConfiguration configuration;

	public YamlFile(final String filePath, final File folder, final UpdateMethod updateMethod) {
		this(filePath, folder, updateMethod, Collections.emptyList());
	}

	/**
	 * @param freeFormSections full paths of sections whose keys are chosen by the
	 *                         admin (e.g. config.mysql-properties). The updater only
	 *                         knows the keys of the bundled file and removes every
	 *                         other one, so these sections are kept as they are.
	 */
	public YamlFile(final String filePath, final File folder, final UpdateMethod updateMethod,
					final List<String> freeFormSections) {
		file = new File(folder, filePath);
		this.updateMethod = updateMethod;
		this.filePath = filePath;

		boolean update = true;
		switch (this.updateMethod){
			case NEVER:
				update = false;
				break;
			case ON_LOAD:
				update = !file.exists();
				break;
		}

		configuration = new YamlConfiguration();

		try {
			configuration.load(file);
		} catch (FileNotFoundException ex) {
            try {
                file.createNewFile();
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        } catch (IOException ex) {
			Bukkit.getLogger().log(Level.SEVERE, "Cannot load " + file, ex);
		} catch (InvalidConfigurationException ex) {
			Bukkit.getLogger().log(Level.SEVERE, "Cannot load " + file, ex);
			return;
		}

		configuration.options().copyDefaults(true);

		if (update) {
			try {
				// Only rewritten when the updater runs anyway; saving a file that is
				// never updated (e.g. a custom language) would drop its comments on
				// servers older than 1.18.
				configuration.save(file);

				// The updater throws for a path that is missing or holds a plain
				// value; in that case it restores the section from the bundled file.
				final List<String> ignoredSections = new ArrayList<>();
				for (String section : freeFormSections) {
					if (configuration.isConfigurationSection(section)) ignoredSections.add(section);
				}

				ConfigUpdater.update(DailyRewardsPlugin.get(), filePath, file, ignoredSections);
				reload();
			} catch (IOException e) {
				throw new RuntimeException(e);
			}
		}
	}

	public YamlConfiguration getConfiguration() {
		return configuration;
	}

	/**
	 * @return false when the file could not be read; the values loaded before stay as they were
	 */
	public boolean reload() {
		try {
			configuration.load(file);
			return true;
		} catch (InvalidConfigurationException | IOException ex) {
			DailyRewardsPlugin.get().getLogger().log(Level.SEVERE, "Cannot load " + file, ex);
			return false;
		}
	}

	public File getFile() {
		return this.file;
	}

	public UpdateMethod getUpdateMethod() {
		return this.updateMethod;
	}

	public String getFilePath() {
		return this.filePath;
	}

	public enum UpdateMethod {
		EVERYTIME, ON_LOAD, NEVER
	}
}