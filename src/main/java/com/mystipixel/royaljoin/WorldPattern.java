package com.mystipixel.royaljoin;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** A world name from config, where {@code *} stands for any text. Letter case is ignored. */
record WorldPattern(String raw, Pattern regex) {

    static WorldPattern of(String raw) {
        String name = raw.trim().toLowerCase(Locale.ROOT);
        StringBuilder regex = new StringBuilder();
        String[] parts = name.split("\\*", -1);
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) {
                regex.append(".*");
            }
            regex.append(Pattern.quote(parts[i]));
        }
        return new WorldPattern(name, Pattern.compile(regex.toString()));
    }

    static List<WorldPattern> all(List<String> raw) {
        List<WorldPattern> patterns = new ArrayList<>(raw.size());
        for (String name : raw) {
            patterns.add(of(name));
        }
        return List.copyOf(patterns);
    }

    boolean exact() {
        return raw.indexOf('*') < 0;
    }

    boolean matches(String world) {
        return regex.matcher(world.toLowerCase(Locale.ROOT)).matches();
    }
}
