package com.mystipixel.royaljoin;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import com.mystipixel.royaljoin.util.HeadTexture;
import com.mystipixel.royaljoin.util.Papi;
import com.mystipixel.royaljoin.util.Text;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataType;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** One configured hotbar item: what it looks like, where it sits, and what clicking it does. */
public final class HotbarItem {

    public enum ClickType {
        RIGHT, LEFT, EITHER;

        static ClickType parse(String raw, String id) throws ConfigException {
            if (raw == null || raw.isBlank()) {
                return RIGHT;
            }
            try {
                return valueOf(raw.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw new ConfigException("item '" + id + "': click '" + raw
                        + "' must be right, left, or either");
            }
        }
    }

    /** A click as the player makes it. The shift ones fall back to the plain click when not configured. */
    enum Trigger {
        RIGHT("right"), LEFT("left"), SHIFT_RIGHT("shift-right"), SHIFT_LEFT("shift-left");

        private final String key;

        Trigger(String key) {
            this.key = key;
        }

        static Trigger of(boolean right, boolean sneaking) {
            if (right) {
                return sneaking ? SHIFT_RIGHT : RIGHT;
            }
            return sneaking ? SHIFT_LEFT : LEFT;
        }
    }

    // RoyalSkyblock keeps an item with this key out of the saved profiles and with the player on a switch
    private static final NamespacedKey KEEP_ACROSS_PROFILES =
            new NamespacedKey("royalskyblock", "keep_across_profiles");

    private final String id;
    private final int slot;              // 0-8, resolved from the 1-9 written in config
    private final Material material;
    private final String name;
    private final List<String> lore;
    private final Map<Trigger, List<ItemAction>> actions;
    private final String permission;     // empty = everyone
    private final List<WorldPattern> worlds;   // empty = every world
    private final boolean whitelist;
    private final boolean locked;
    private final boolean glow;
    private final int customModelData;   // -1 = none
    private final NamespacedKey itemModel;   // null = the material's own
    private final String skullOwner;     // empty = none
    private final String texture;        // base64, null = none
    private final int priority;          // decides which item gets a slot two of them want
    private final int refreshSeconds;    // 0 = only when the item is applied
    private final int cooldownSeconds;   // 0 = none of its own
    private final boolean openBlocks;

    private HotbarItem(String id, ConfigurationSection sec) throws ConfigException {
        this.id = id;
        String rawMaterial = stringValue(sec, "material", "NETHER_STAR", id);
        this.material = Material.matchMaterial(rawMaterial);
        if (material == null || !material.isItem()) {
            throw new ConfigException("item '" + id + "': material '" + rawMaterial + "' is not a valid item");
        }

        // Config counts hotbar slots 1-9 left to right; the inventory indexes them 0-8.
        int configured = intValue(sec, "slot", 9, id);
        if (configured < 1 || configured > 9) {
            throw new ConfigException("item '" + id + "': slot " + configured + " is outside 1-9");
        }
        this.slot = configured - 1;

        this.name = stringValue(sec, "name", "&f" + id, id);
        this.lore = stringList(sec, "lore", id);
        this.actions = readActions(sec, id);
        this.permission = stringValue(sec, "permission", "", id);
        this.worlds = WorldPattern.all(stringList(sec, "worlds", id));
        this.whitelist = normalizeWorldMode(stringValue(sec, "world-mode", "blacklist", id), id).equals("whitelist");
        this.locked = booleanValue(sec, "locked", true, id);
        this.glow = booleanValue(sec, "glow", false, id);
        this.customModelData = intValue(sec, "custom-model-data", -1, id);
        this.itemModel = readItemModel(stringValue(sec, "item-model", "", id), id);
        this.skullOwner = stringValue(sec, "skull-owner", "", id).trim();
        this.texture = readTexture(stringValue(sec, "texture", "", id), id);
        if ((!skullOwner.isEmpty() || texture != null) && material != Material.PLAYER_HEAD) {
            throw new ConfigException("item '" + id + "': skull-owner and texture need material PLAYER_HEAD");
        }
        this.priority = intValue(sec, "priority", 0, id);
        this.refreshSeconds = notNegative(sec, "refresh-seconds", id);
        this.cooldownSeconds = notNegative(sec, "cooldown-seconds", id);
        this.openBlocks = booleanValue(sec, "open-blocks", false, id);
    }

    public static HotbarItem load(String id, ConfigurationSection sec) throws ConfigException {
        return new HotbarItem(id, sec);
    }

    /** {@code command} with {@code click} is the short form; entries under {@code clicks} add to or replace it. */
    static Map<Trigger, List<ItemAction>> readActions(ConfigurationSection sec, String id) throws ConfigException {
        Map<Trigger, List<ItemAction>> actions = new EnumMap<>(Trigger.class);
        boolean asConsole = booleanValue(sec, "as-console", false, id);
        ClickType click = ClickType.parse(stringValue(sec, "click", "right", id), id);
        String rawCommand = stringValue(sec, "command", "", id);
        if (!rawCommand.isBlank() || !sec.contains("clicks")) {
            List<ItemAction> command = List.of(ItemAction.command(normalizeCommand(rawCommand, id), asConsole));
            if (click != ClickType.LEFT) {
                actions.put(Trigger.RIGHT, command);
            }
            if (click != ClickType.RIGHT) {
                actions.put(Trigger.LEFT, command);
            }
        }
        if (!sec.contains("clicks")) {
            return actions;
        }
        ConfigurationSection clicks = sec.getConfigurationSection("clicks");
        if (clicks == null) {
            throw new ConfigException("item '" + id + "': clicks must be a section");
        }
        for (String key : clicks.getKeys(false)) {
            Trigger trigger = Arrays.stream(Trigger.values()).filter(t -> t.key.equalsIgnoreCase(key))
                    .findFirst().orElseThrow(() -> new ConfigException("item '" + id + "': clicks." + key
                            + " must be right, left, shift-right or shift-left"));
            List<String> lines = clicks.isString(key) ? List.of(clicks.getString(key))
                    : stringList(clicks, key, id);
            List<ItemAction> parsed = new ArrayList<>(lines.size());
            for (String line : lines) {
                parsed.add(ItemAction.parse(line, asConsole, id));
            }
            actions.put(trigger, List.copyOf(parsed));
        }
        if (actions.values().stream().allMatch(List::isEmpty)) {
            throw new ConfigException("item '" + id + "': clicks has nothing to run");
        }
        return actions;
    }

    private static NamespacedKey readItemModel(String raw, String id) throws ConfigException {
        if (raw.isBlank()) {
            return null;
        }
        NamespacedKey model = NamespacedKey.fromString(raw.trim());
        if (model == null) {
            throw new ConfigException("item '" + id + "': item-model '" + raw + "' must look like namespace:path");
        }
        return model;
    }

    private static String readTexture(String raw, String id) throws ConfigException {
        if (raw.isBlank()) {
            return null;
        }
        String texture = HeadTexture.toBase64(raw);
        if (texture == null) {
            throw new ConfigException("item '" + id + "': texture must be a head's base64 value or its"
                    + " textures.minecraft.net address");
        }
        return texture;
    }

    /** Build the item for this player. Placeholders in name and lore are as fresh as the last apply. */
    public ItemStack build(NamespacedKey key, Player player) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.displayName(Text.item(Papi.apply(player, name)));
            if (!lore.isEmpty()) {
                List<Component> lines = new ArrayList<>(lore.size());
                for (String line : lore) {
                    lines.add(Text.item(Papi.apply(player, line)));
                }
                meta.lore(lines);
            }
            if (glow) {
                meta.setEnchantmentGlintOverride(true);
            }
            if (customModelData >= 0) {
                meta.setCustomModelData(customModelData);
            }
            if (itemModel != null) {
                meta.setItemModel(itemModel);
            }
            if (meta instanceof SkullMeta skull) {
                applySkull(skull, player);
            }
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ADDITIONAL_TOOLTIP);
            // identify by tag, not material or name: two items can share a material, and names change
            meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, id);
            if (!holdsItems(material)) {
                meta.getPersistentDataContainer().set(KEEP_ACROSS_PROFILES, PersistentDataType.BYTE, (byte) 1);
            }
            stack.setItemMeta(meta);
        }
        return stack;
    }

    private void applySkull(SkullMeta skull, Player player) {
        if (texture != null) {
            PlayerProfile profile = Bukkit.createProfile(
                    UUID.nameUUIDFromBytes(texture.getBytes(StandardCharsets.UTF_8)));
            profile.setProperty(new ProfileProperty("textures", texture));
            skull.setPlayerProfile(profile);
            return;
        }
        String owner = Papi.apply(player, skullOwner.replace("%player%", player.getName())).trim();
        if (owner.equalsIgnoreCase(player.getName())) {
            skull.setPlayerProfile(player.getPlayerProfile());   // already has the skin
        } else if (owner.matches("[A-Za-z0-9_]{1,16}")) {
            skull.setPlayerProfile(Bukkit.createProfile(owner));
        }
    }

    // a profile switch would carry whatever is inside along with it
    static boolean holdsItems(Material material) {
        return material.name().endsWith("BUNDLE") || material.name().endsWith("SHULKER_BOX");
    }

    /** Whether this item should exist for the player right now, in their current world. */
    public boolean appliesTo(Player player) {
        if (!permission.isBlank() && !player.hasPermission(permission)) {
            return false;
        }
        if (worlds.isEmpty()) {
            return true;
        }
        boolean listed = worlds.stream().anyMatch(w -> w.matches(player.getWorld().getName()));
        return whitelist == listed;
    }

    public String id() { return id; }
    public int slot() { return slot; }
    public boolean locked() { return locked; }
    int refreshSeconds() { return refreshSeconds; }
    int cooldownSeconds() { return cooldownSeconds; }
    boolean openBlocks() { return openBlocks; }

    /** What this click does; empty means the click isn't one this item reacts to. */
    List<ItemAction> actions(Trigger trigger) {
        List<ItemAction> own = actions.get(trigger);
        if (own == null && trigger == Trigger.SHIFT_RIGHT) {
            own = actions.get(Trigger.RIGHT);
        } else if (own == null && trigger == Trigger.SHIFT_LEFT) {
            own = actions.get(Trigger.LEFT);
        }
        return own == null ? List.of() : own;
    }

    public int priority() { return priority; }
    boolean whitelist() { return whitelist; }

    static String normalizeCommand(String raw, String id) throws ConfigException {
        String command = raw == null ? "" : raw.trim();
        if (command.startsWith("/")) command = command.substring(1).trim();
        if (command.isBlank() || command.chars().allMatch(character -> character == '/')) {
            throw new ConfigException("item '" + id + "': command is blank after normalization");
        }
        return command;
    }

    static String normalizeWorldMode(String raw, String id) throws ConfigException {
        String mode = raw == null ? "blacklist" : raw.trim().toLowerCase(Locale.ROOT);
        if (!mode.equals("whitelist") && !mode.equals("blacklist")) {
            throw new ConfigException("item '" + id + "': world-mode '" + mode
                    + "' must be whitelist or blacklist");
        }
        return mode;
    }

    private static int notNegative(ConfigurationSection sec, String path, String id) throws ConfigException {
        int value = intValue(sec, path, 0, id);
        if (value < 0) {
            throw new ConfigException("item '" + id + "': " + path + " must not be negative");
        }
        return value;
    }

    private static String stringValue(ConfigurationSection sec, String path, String fallback, String id)
            throws ConfigException {
        if (!sec.contains(path)) return fallback;
        Object raw = sec.get(path);
        if (!(raw instanceof String value)) {
            throw new ConfigException("item '" + id + "': " + path + " must be text");
        }
        return value;
    }

    private static int intValue(ConfigurationSection sec, String path, int fallback, String id)
            throws ConfigException {
        if (!sec.contains(path)) return fallback;
        Object raw = sec.get(path);
        if (!(raw instanceof Number number) || number.doubleValue() != number.intValue()) {
            throw new ConfigException("item '" + id + "': " + path + " must be an integer");
        }
        return number.intValue();
    }

    private static boolean booleanValue(ConfigurationSection sec, String path, boolean fallback, String id)
            throws ConfigException {
        if (!sec.contains(path)) return fallback;
        Object raw = sec.get(path);
        if (!(raw instanceof Boolean value)) {
            throw new ConfigException("item '" + id + "': " + path + " must be true or false");
        }
        return value;
    }

    private static List<String> stringList(ConfigurationSection sec, String path, String id)
            throws ConfigException {
        if (!sec.contains(path)) return List.of();
        Object raw = sec.get(path);
        if (!(raw instanceof List<?> values) || values.stream().anyMatch(value -> !(value instanceof String))) {
            throw new ConfigException("item '" + id + "': " + path + " must be a list of text values");
        }
        return values.stream().map(String.class::cast).toList();
    }
}
