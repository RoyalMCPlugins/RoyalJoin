package com.mystipixel.royaljoin;

import net.kyori.adventure.key.InvalidKeyException;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;

import java.util.Locale;

/**
 * One thing a click does. Written as a command, or with a {@code [console]}, {@code [player]},
 * {@code [message]} or {@code [sound]} prefix.
 */
record ItemAction(Type type, String text, Sound sound) {

    enum Type { PLAYER_COMMAND, CONSOLE_COMMAND, MESSAGE, SOUND }

    static ItemAction command(String command, boolean asConsole) {
        return new ItemAction(asConsole ? Type.CONSOLE_COMMAND : Type.PLAYER_COMMAND, command, null);
    }

    static ItemAction parse(String raw, boolean asConsole, String id) throws ConfigException {
        String line = raw.trim();
        int end = line.indexOf(']');
        if (!line.startsWith("[") || end < 0) {
            return command(HotbarItem.normalizeCommand(line, id), asConsole);
        }
        String prefix = line.substring(1, end).trim().toLowerCase(Locale.ROOT);
        String rest = line.substring(end + 1).trim();
        return switch (prefix) {
            case "console" -> command(HotbarItem.normalizeCommand(rest, id), true);
            case "player" -> command(HotbarItem.normalizeCommand(rest, id), false);
            case "message" -> new ItemAction(Type.MESSAGE, rest, null);
            case "sound" -> new ItemAction(Type.SOUND, rest, parseSound(rest, id));
            default -> throw new ConfigException("item '" + id + "': [" + prefix
                    + "] must be [player], [console], [message] or [sound]");
        };
    }

    // "<sound> [volume] [pitch]"
    private static Sound parseSound(String text, String id) throws ConfigException {
        String[] parts = text.split("\\s+");
        try {
            float volume = parts.length > 1 ? Float.parseFloat(parts[1]) : 1f;
            float pitch = parts.length > 2 ? Float.parseFloat(parts[2]) : 1f;
            if (parts[0].isEmpty() || parts.length > 3 || !Float.isFinite(volume) || volume < 0
                    || !Float.isFinite(pitch)) {
                throw new NumberFormatException();
            }
            return Sound.sound(Key.key(parts[0].toLowerCase(Locale.ROOT)), Sound.Source.MASTER, volume, pitch);
        } catch (NumberFormatException | InvalidKeyException e) {
            throw new ConfigException("item '" + id + "': [sound] " + text
                    + " must be a sound id, then optionally volume and pitch", e);
        }
    }
}
