package eu.athelion.dailyrewards.util;

import com.google.common.base.Splitter;
import eu.athelion.dailyrewards.DailyRewardsPlugin;
import eu.athelion.dailyrewards.hook.HookManager;
import eu.athelion.dailyrewards.manager.reward.ActionType;
import eu.athelion.dailyrewards.manager.reward.RewardAction;
import me.clip.placeholderapi.PlaceholderAPI;
import net.md_5.bungee.api.ChatColor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.awt.*;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.List;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public class TextUtil {
    private static Method COLOR_FROM_CHAT_COLOR;
    private static Method CHAT_COLOR_FROM_COLOR;
    private static final boolean hexSupport;
    // Only real hex digits, Color.decode throws on anything else (e.g. <#gggggg>),
    // which used to abort whatever was being colorized.
    private static final Pattern gradient = Pattern.compile("<(#[A-Fa-f0-9]{6})>(.*?)</(#[A-Fa-f0-9]{6})>");;
    private static final Pattern singleHexColor = Pattern.compile("<(#[A-Fa-f0-9]{6})>(.*?)");
    private static final Pattern legacyGradient = Pattern.compile("<(&[A-Za-z0-9])>(.*?)</(&[A-Za-z0-9])>");;
    private static final Pattern rgb = Pattern.compile("&\\{(#[A-Fa-f0-9]{6})}");;
    // &#ffffff, the format most other plugins use.
    private static final Pattern ampersandHex = Pattern.compile("&#([A-Fa-f0-9]{6})");

    static {
        try {
            COLOR_FROM_CHAT_COLOR = ChatColor.class.getDeclaredMethod("getColor");
            CHAT_COLOR_FROM_COLOR = ChatColor.class.getDeclaredMethod("of", Color.class);
        } catch (NoSuchMethodException e) {
            COLOR_FROM_CHAT_COLOR = null;
            CHAT_COLOR_FROM_COLOR = null;
        }
        hexSupport = CHAT_COLOR_FROM_COLOR != null;
    }

    public static String colorize(String text) {
        return colorize(text, '&');
    }

    public static List<String> colorize(List<String> list) {
        List<String> coloredList = new ArrayList<>();
        for (String line : list) {
            coloredList.add(colorize(line));
        }

        return coloredList;
    }

    public static String colorize(String text, char colorSymbol) {
        if (text == null) {
            text = "Not found";
        }

        // Before the other formats, the gradients only handle <#...> colors.
        if (colorSymbol == '&') {
            text = replaceAmpersandHex(text);
        }

        Matcher g = gradient.matcher(text);
        Matcher l = legacyGradient.matcher(text);
        Matcher r = rgb.matcher(text);
        Matcher s = singleHexColor.matcher(text);

        while (g.find()) {
            Color start = Color.decode(g.group(1));
            String between = g.group(2);
            Color end = Color.decode(g.group(3));
            if (hexSupport) text = text.replace(g.group(0), rgbGradient(between, start, end, colorSymbol));
            else text = text.replace(g.group(0), between);
        }
        while (l.find()) {
            char first = l.group(1).charAt(1);
            String between = l.group(2);
            char second = l.group(3).charAt(1);
            ChatColor firstColor = ChatColor.getByChar(first);
            ChatColor secondColor = ChatColor.getByChar(second);
            if (firstColor == null) firstColor = ChatColor.WHITE;
            if (secondColor == null) secondColor = ChatColor.WHITE;
            if (hexSupport) text = text.replace(l.group(0), rgbGradient(between, fromChatColor(firstColor), fromChatColor(secondColor), colorSymbol));
            else text = text.replace(l.group(0), between);
        }
        while (r.find()) {
            if (hexSupport) {
                ChatColor color = fromColor(Color.decode(r.group(1)));
                text = text.replace(r.group(0), color + "");
            } else {
                text = text.replace(r.group(0), "");
            }
        }
        while (s.find()) {
            Color color = Color.decode(s.group(1));
            String content = s.group(2);
            if (hexSupport) {
                ChatColor chatColor = fromColor(color);
                text = text.replace(s.group(0), chatColor + content);
            } else {
                text = text.replace(s.group(0), content);
            }
        }

        return ChatColor.translateAlternateColorCodes(colorSymbol, text);
    }

    /**
     * Turns &#ffffff into a hex color. Servers before 1.16 cannot show hex colors,
     * so the code is removed there instead of being printed as text.
     */
    private static String replaceAmpersandHex(String text) {
        if (text.indexOf("&#") == -1) {
            return text;
        }

        final Matcher matcher = ampersandHex.matcher(text);
        final StringBuffer buffer = new StringBuffer();
        while (matcher.find()) {
            final String replacement = hexSupport
                    ? fromColor(new Color(Integer.parseInt(matcher.group(1), 16))).toString()
                    : "";
            matcher.appendReplacement(buffer, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(buffer);
        return buffer.toString();
    }

    public static String removeColors(String text) {
        return ChatColor.stripColor(text);
    }

    public static List<Character> charactersWithoutColors(String text) {
        text = removeColors(text);
        final List<Character> result = new ArrayList<>();
        for (char var : text.toCharArray()) {
            result.add(var);
        }
        return result;
    }

    public static List<String> charactersWithColors(String text) {
        return charactersWithColors(text, '§');
    }

    public static List<String> charactersWithColors(String text, char colorSymbol) {
        final List<String> result = new ArrayList<>();
        StringBuilder colors = new StringBuilder();
        boolean colorInput = false;
        boolean reading = false;
        for (char var : text.toCharArray()) {
            if (colorInput) {
                colors.append(var);
                colorInput = false;
            } else {
                if (var == colorSymbol) {
                    if (!reading) {
                        colors = new StringBuilder();
                    }
                    colorInput = true;
                    reading = true;
                    colors.append(var);
                } else {
                    reading = false;
                    result.add(colors.toString() + var);
                }
            }
        }
        return result;
    }

    private static String rgbGradient(String text, Color start, Color end, char colorSymbol) {
        final StringBuilder builder = new StringBuilder();
        text = ChatColor.translateAlternateColorCodes(colorSymbol, text);
        final List<String> characters = charactersWithColors(text);
        final double[] red = linear(start.getRed(), end.getRed(), characters.size());
        final double[] green = linear(start.getGreen(), end.getGreen(), characters.size());
        final double[] blue = linear(start.getBlue(), end.getBlue(), characters.size());
        if (text.length() == 1) {
            return fromColor(end) + text;
        }
        for (int i = 0; i < characters.size(); i++) {
            String currentText = characters.get(i);
            ChatColor current = fromColor(new Color((int) Math.round(red[i]), (int) Math.round(green[i]), (int) Math.round(blue[i])));
            builder.append(current).append(currentText.replace("§r", ""));
        }
        return builder.toString();
    }

    private static double[] linear(double from, double to, int max) {
        final double[] res = new double[max];
        // A single (colored) character would divide by zero and come out black.
        if (max == 1) {
            res[0] = to;
            return res;
        }
        for (int i = 0; i < max; i++) {
            res[i] = from + i * ((to - from) / (max - 1));
        }
        return res;
    }

    private static Color fromChatColor(ChatColor color) {
        try {
            return (Color) COLOR_FROM_CHAT_COLOR.invoke(color);
        } catch (IllegalAccessException | InvocationTargetException e) {
            throw new RuntimeException(e);
        }
    }

    private static ChatColor fromColor(Color color) {
        try {
            return (ChatColor) CHAT_COLOR_FROM_COLOR.invoke(null, color);
        } catch (IllegalAccessException | InvocationTargetException e) {
            throw new RuntimeException(e);
        }
    }

    public static String formatTime(String message, long remainingTime) {
        return replaceString(message, new HashMap<String, String>() {{
            put("%days%", String.valueOf(TimeUnit.MILLISECONDS.toDays(remainingTime)));
            put("%hours%", String.valueOf(TimeUnit.MILLISECONDS.toHours(remainingTime) - TimeUnit.DAYS.toHours(TimeUnit.MILLISECONDS.toDays(remainingTime))));
            put("%minutes%", String.format("%02d", TimeUnit.MILLISECONDS.toMinutes(remainingTime) - TimeUnit.HOURS.toMinutes(TimeUnit.MILLISECONDS.toHours(remainingTime))));
            put("%seconds%", String.format("%02d", TimeUnit.MILLISECONDS.toSeconds(remainingTime) - TimeUnit.MINUTES.toSeconds(TimeUnit.MILLISECONDS.toMinutes(remainingTime))));
        }});
    }

    /**
     * Replaces all keys in a single pass, like commons-lang's replaceEach: replaced
     * text is not scanned again, and at each position the earliest match wins.
     * commons-lang 2 is no longer part of the Bukkit API, so it is not used here.
     */
    public static String replaceString(String messageToReplace, final Map<String, String> definitions){
        if (messageToReplace == null || definitions.isEmpty()) {
            return messageToReplace;
        }

        StringBuilder result = null;
        int position = 0;
        while (true) {
            int matchIndex = -1;
            Map.Entry<String, String> match = null;
            for (Map.Entry<String, String> definition : definitions.entrySet()) {
                final String key = definition.getKey();
                if (key == null || key.isEmpty() || definition.getValue() == null) continue;

                final int index = messageToReplace.indexOf(key, position);
                if (index != -1 && (matchIndex == -1 || index < matchIndex)) {
                    matchIndex = index;
                    match = definition;
                }
            }

            if (match == null) break;

            if (result == null) result = new StringBuilder(messageToReplace.length());
            result.append(messageToReplace, position, matchIndex).append(match.getValue());
            position = matchIndex + match.getKey().length();
        }

        if (result == null) {
            return messageToReplace;
        }
        return result.append(messageToReplace, position, messageToReplace.length()).toString();
    }

    public static List<String> replaceList(List<String> lore, final Map<String, String> definitions) {
        if (definitions.isEmpty()) {
            return new ArrayList<>(lore);
        }

        // Keys and values are literal text: a $ or \ in a value (e.g. in a cooldown
        // format) used to throw, and regex characters in a key changed the pattern.
        String patternString = "%(" + definitions.keySet().stream()
                .map(Pattern::quote)
                .collect(Collectors.joining("|")) + ")%";
        Pattern pattern = Pattern.compile(patternString);

        return lore.stream()
                .map(line -> {
                    Matcher matcher = pattern.matcher(line);
                    StringBuffer sb = new StringBuffer();
                    while (matcher.find()) {
                        final String value = definitions.get(matcher.group(1));
                        matcher.appendReplacement(sb, Matcher.quoteReplacement(value == null ? matcher.group() : value));
                    }
                    matcher.appendTail(sb);
                    return sb.toString();
                })
                .collect(Collectors.toList());
    }

    public static String applyPlaceholdersToString(Player player, String text) {
        return HookManager.isHookEnabled(HookManager.getPlaceholderApiHook()) && PlaceholderAPI.containsPlaceholders(text) ? PlaceholderAPI.setPlaceholders(player, text) : text;
    }

    public static List<String> applyPlaceholdersToList(Player player, List<String> list) {
        if (HookManager.isHookEnabled(HookManager.getPlaceholderApiHook())) {
            return PlaceholderAPI.setPlaceholders(player, list);
        } else return list;
    }

    public static void sendListToPlayer(final CommandSender player, final List<String> list) {
        list.forEach(player::sendMessage);
    }

    /**
     * Lines that cannot be parsed are left out. They are reported once when the
     * rewards are loaded, see {@link #validateActions(String, List)}, instead of on
     * every claim.
     */
    public static List<RewardAction> findAndReturnActions(List<String> actions) {
        final List<RewardAction> actionList = new ArrayList<>();
        if (actions == null) return actionList;

        for (String line : actions) {
            final RewardAction action = parseAction(line, null);
            if (action != null) actionList.add(action);
        }
        return actionList;
    }

    /**
     * Reports the reward lines that would be skipped on a claim. A missing "]" used
     * to throw in the middle of a claim, after the cooldown had been applied, so a
     * typo in the config cost players the reward.
     *
     * @param configKey the key the lines come from, e.g. daily-rewards
     */
    public static void validateActions(String configKey, List<String> actions) {
        if (actions == null) {
            DailyRewardsPlugin.get().getLogger().warning(configKey + " must be a list of reward actions, players would receive nothing.");
            return;
        }

        for (String line : actions) {
            final String[] problem = new String[1];
            parseAction(line, problem);
            if (problem[0] != null) {
                DailyRewardsPlugin.get().getLogger().warning(String.format(
                        "%s: '%s' is skipped, %s.", configKey, line, problem[0]));
            }
        }
    }

    /**
     * [action] statement, or just a statement that is run as a console command.
     *
     * @param problem when not null, its first element is set to the reason the line
     *                was rejected
     * @return null when the line cannot be parsed
     */
    private static RewardAction parseAction(String line, String[] problem) {
        final String trimmed = line == null ? "" : line.trim();
        String action = "CONSOLE";
        String statement = trimmed;

        if (trimmed.isEmpty()) {
            if (problem != null) problem[0] = "the line is empty";
            return null;
        }

        if (trimmed.startsWith("[")) {
            final int endIndex = trimmed.indexOf(']');
            if (endIndex == -1) {
                if (problem != null) problem[0] = "the action is missing its closing ]";
                return null;
            }
            action = trimmed.substring(1, endIndex).trim();
            statement = trimmed.substring(endIndex + 1).trim();
        }

        final ActionType actionType;
        try {
            actionType = ActionType.valueOf(action.toUpperCase(Locale.ENGLISH));
        } catch (IllegalArgumentException ex) {
            if (problem != null) problem[0] = "'" + action + "' is not a reward action";
            return null;
        }

        return RewardAction.builder()
                .setActionType(actionType)
                .setExecutedCommand(statement)
                .build();
    }

    public static Set<String> getPlaceholders(String message, String symbol) {
        final String regex;
        if (symbol.equalsIgnoreCase("%")) regex = "%\\w+%";
        else if (symbol.equalsIgnoreCase("[")) regex = "\\[.*]";
        else regex = "\\{.*}";
        final Pattern pattern = Pattern.compile(regex);
        final Set<String> words = new HashSet<>();

        Matcher matcher = pattern.matcher(message);

        while (matcher.find()) {
            words.add(matcher.group());
        }

        return words;
    }

    public static List<String> replaceListAsString(String listAsStringToReplace, final Map<String, String> definitions) {
        return Splitter.on("ᴪ").splitToList(replaceString(listAsStringToReplace, definitions));
    }
}
