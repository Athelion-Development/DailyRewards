package eu.athelion.dailyrewards.util;

import com.cryptomorin.xseries.XSound;
import org.bukkit.*;
import org.bukkit.entity.Player;

import java.util.Locale;
import java.util.Optional;

public class PlayerUtil {

    public static float getPlayersPlayTimeInMinutes(final Player player) {
        return (float) (player.getStatistic(Statistic.valueOf(VersionUtil.isLegacyVersion() ? "PLAY_ONE_TICK" : "PLAY_ONE_MINUTE")) / 20.0 / 60.0);
    }

    /**
     * Plays a sound by name. XSound maps the name to the running version, so the
     * 1.13+ names from the default config also work on 1.8-1.12 (and the other way
     * around), where Sound.valueOf used to fail silently. "none" or an empty value
     * plays nothing.
     */
    public static void playSound(Player player, String sound) {
        if (player == null || sound == null) return;

        final String name = sound.trim();
        if (name.isEmpty() || name.equalsIgnoreCase("none")) return;

        try {
            final Optional<XSound> xSound = XSound.of(name);
            if (xSound.isPresent()) {
                xSound.get().play(player, 1f, 1f);
                return;
            }
        } catch (Throwable ignored) {
            // XSound could not handle this server version, try the plain Bukkit name.
        }

        try {
            player.playSound(player.getLocation(), Sound.valueOf(name.toUpperCase(Locale.ENGLISH)), 1f, 1f);
        } catch (IllegalArgumentException ignored) {
            // Unknown sound name.
        }
    }
}
