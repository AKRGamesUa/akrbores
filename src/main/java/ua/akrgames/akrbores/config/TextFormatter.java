package ua.akrgames.akrbores.config;

import org.bukkit.ChatColor;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class TextFormatter {
    private static final Pattern GRADIENT = Pattern.compile("<GRADIENT:#([0-9A-Fa-f]{6})>(.*?)</GRADIENT:#([0-9A-Fa-f]{6})>");
    private static final Pattern SOLID = Pattern.compile("<SOLID:#([0-9A-Fa-f]{6})>");
    private static final Pattern LEGACY_HEX = Pattern.compile("§([0-9A-Fa-f]{6})");

    private TextFormatter() {
    }

    static String colorize(String message) {
        if (message == null) {
            return "";
        }
        message = replaceHex(SOLID, message);
        message = replaceHex(LEGACY_HEX, message);
        message = ChatColor.translateAlternateColorCodes('&', message);
        Matcher matcher = GRADIENT.matcher(message);
        StringBuffer result = new StringBuffer();
        while (matcher.find()) {
            matcher.appendReplacement(result, Matcher.quoteReplacement(gradient(matcher.group(2),
                    Integer.parseInt(matcher.group(1), 16), Integer.parseInt(matcher.group(3), 16))));
        }
        matcher.appendTail(result);
        return result.toString();
    }

    private static String replaceHex(Pattern pattern, String message) {
        Matcher matcher = pattern.matcher(message);
        StringBuffer result = new StringBuffer();
        while (matcher.find()) {
            matcher.appendReplacement(result, Matcher.quoteReplacement(hexColor(Integer.parseInt(matcher.group(1), 16))));
        }
        matcher.appendTail(result);
        return result.toString();
    }

    private static String gradient(String text, int start, int end) {
        String visible = ChatColor.stripColor(text);
        int length = visible.codePointCount(0, visible.length());
        StringBuilder result = new StringBuilder();
        StringBuilder styles = new StringBuilder();
        int position = 0;
        for (int offset = 0; offset < text.length();) {
            if (text.charAt(offset) == '§' && offset + 1 < text.length()
                    && "0123456789abcdefklmnorx".indexOf(Character.toLowerCase(text.charAt(offset + 1))) >= 0) {
                char code = Character.toLowerCase(text.charAt(offset + 1));
                if ("klmno".indexOf(code) >= 0) {
                    styles.append('§').append(code);
                } else {
                    styles.setLength(0);
                }
                offset += 2;
                continue;
            }
            double ratio = length > 1 ? (double) position / (length - 1) : 0;
            int red = interpolate(start >> 16 & 255, end >> 16 & 255, ratio);
            int green = interpolate(start >> 8 & 255, end >> 8 & 255, ratio);
            int blue = interpolate(start & 255, end & 255, ratio);
            int codePoint = text.codePointAt(offset);
            result.append(hexColor(red << 16 | green << 8 | blue)).append(styles).appendCodePoint(codePoint);
            offset += Character.charCount(codePoint);
            position++;
        }
        return result.toString();
    }

    private static int interpolate(int start, int end, double ratio) {
        return (int) (start + (end - start) * ratio);
    }

    private static String hexColor(int rgb) {
        StringBuilder result = new StringBuilder("§x");
        for (int shift = 20; shift >= 0; shift -= 4) {
            result.append('§').append(Character.forDigit(rgb >> shift & 15, 16));
        }
        return result.toString();
    }
}
