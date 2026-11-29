package eu.athelion.dailyrewards.util;

import org.bukkit.*;
import org.bukkit.entity.Player;

import java.util.Locale;

public class PlayerUtil {

    public static float getPlayersPlayTimeInMinutes(final Player player) {
        return (float) (player.getStatistic(Statistic.valueOf(VersionUtil.isLegacyVersion() ? "PLAY_ONE_TICK" : "PLAY_ONE_MINUTE")) / 20.0 / 60.0);
    }

    public static void playSound(Player player, String sound){
        Sound soundToPlay;
        try {
            sound = sound.toUpperCase(Locale.ENGLISH);
            soundToPlay = Sound.valueOf(sound);
            player.playSound(player.getLocation(), soundToPlay, 1f, 1f);
        } catch (IllegalArgumentException | NullPointerException ignored){
            //
        }
    }
}
