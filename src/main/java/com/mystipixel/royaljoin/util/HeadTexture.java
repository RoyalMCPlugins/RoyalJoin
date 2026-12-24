package com.mystipixel.royaljoin.util;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.regex.Pattern;

/** Head textures as people copy them: the long base64 value, the texture URL, or the URL's last part. */
public final class HeadTexture {

    private static final Pattern URL =
            Pattern.compile("https?://textures\\.minecraft\\.net/texture/([0-9a-fA-F]{32,64})");
    private static final Pattern HASH = Pattern.compile("[0-9a-fA-F]{32,64}");

    private HeadTexture() {
    }

    /** The base64 value a player profile takes, or null if the text is none of the three forms. */
    public static String toBase64(String raw) {
        String text = raw.trim();
        var url = URL.matcher(text);
        if (url.matches()) {
            return encode(url.group(1));
        }
        if (HASH.matcher(text).matches()) {
            return encode(text);
        }
        try {
            String json = new String(Base64.getDecoder().decode(text), StandardCharsets.UTF_8);
            return URL.matcher(json).find() ? text : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static String encode(String hash) {
        String json = "{\"textures\":{\"SKIN\":{\"url\":\"http://textures.minecraft.net/texture/" + hash + "\"}}}";
        return Base64.getEncoder().encodeToString(json.getBytes(StandardCharsets.UTF_8));
    }
}
