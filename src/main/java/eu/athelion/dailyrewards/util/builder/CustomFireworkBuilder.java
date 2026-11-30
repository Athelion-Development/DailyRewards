package eu.athelion.dailyrewards.util.builder;

import eu.athelion.dailyrewards.DailyRewardsPlugin;
import org.bukkit.Color;
import org.bukkit.FireworkEffect;
import org.bukkit.Location;
import org.bukkit.entity.Firework;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.metadata.FixedMetadataValue;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class CustomFireworkBuilder {
    public static final String NO_DAMAGE_METADATA = "nodamage";

    private List<Color> colors;
    private FireworkEffect.Type type;
    private int power;

    private CustomFireworkBuilder() {
        this.colors = new ArrayList<Color>() {{
            add(Color.BLUE);
        }};

        this.type = FireworkEffect.Type.BALL;
        this.power = 1;
    }

    @NotNull
    public static CustomFireworkBuilder builder() {
        return new CustomFireworkBuilder();
    }

    @NotNull
    public CustomFireworkBuilder setColors(@NotNull List<Color> colors) {
        this.colors = colors;
        return this;
    }

    @NotNull
    public CustomFireworkBuilder setType(@NotNull FireworkEffect.Type type) {
        this.type = type;
        return this;
    }

    @NotNull
    public CustomFireworkBuilder setPower(int power) {
        this.power = power;
        return this;
    }

    public void launch(Location location) {
        Firework firework = location.getWorld().spawn(location, Firework.class);
        // Read by FireworkDamageListener.
        firework.setMetadata(NO_DAMAGE_METADATA, new FixedMetadataValue(DailyRewardsPlugin.get(), true));
        FireworkMeta fireworkMeta = firework.getFireworkMeta();

        FireworkEffect.Builder effectBuilder = FireworkEffect.builder();
        for (Color color : colors) {
            effectBuilder.withColor(color);
        }
        effectBuilder.with(this.type);

        fireworkMeta.addEffect(effectBuilder.build());
        fireworkMeta.setPower(this.power);
        firework.setFireworkMeta(fireworkMeta);
    }

    public static CustomFireworkBuilder fromString(String configString) {
        CustomFireworkBuilder builder = new CustomFireworkBuilder();

        if (configString == null || configString.isEmpty()) {
            return builder;
        }

        String[] keyValuePairs = configString.split(",");
        for (String pair : keyValuePairs) {
            String[] parts = pair.split(":");
            if (parts.length != 2) {
                continue;
            }

            String key = parts[0].trim();
            String value = parts[1].trim();

            switch (key) {
                case "colors":
                    List<Color> colors = parseColors(value);
                    // A firework effect without any color cannot be built.
                    if (!colors.isEmpty()) builder.setColors(colors);
                    break;
                case "type":
                    try {
                        builder.setType(FireworkEffect.Type.valueOf(value.toUpperCase(Locale.ENGLISH)));
                    } catch (IllegalArgumentException ex) {
                        DailyRewardsPlugin.get().getLogger().warning("Invalid firework type: " + value);
                    }
                    break;
                case "power":
                    try {
                        int power = Integer.parseInt(value);
                        builder.setPower(power);
                    } catch (NumberFormatException ignored) {
                    }
                    break;
                default:
            }
        }

        return builder;
    }

    private static List<Color> parseColors(String colorsString) {
        List<Color> colors = new ArrayList<>();
        // Braces are optional; without them substring(0, -1) used to throw.
        final int start = colorsString.indexOf('{');
        final int end = colorsString.indexOf('}');
        final String list = start != -1 && end > start ? colorsString.substring(start + 1, end) : colorsString;
        for (String colorString : list.split(";")) {
            try {
                Color color = Color.fromRGB(Integer.parseInt(colorString.trim(), 16));
                colors.add(color);
            } catch (IllegalArgumentException e) {
                DailyRewardsPlugin.get().getLogger().warning("Invalid firework color: " + colorString);
            }
        }
        return colors;
    }
}