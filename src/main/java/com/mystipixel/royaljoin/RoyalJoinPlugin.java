package com.mystipixel.royaljoin;

import com.mystipixel.royalcommon.config.MissingKeys;
import com.mystipixel.royalcommon.config.ConfigFile;
import com.mystipixel.royalcommon.config.BadYamlException;
import com.mystipixel.royaljoin.command.RoyalJoinCommand;
import com.mystipixel.royaljoin.message.MessageManager;
import org.bstats.bukkit.Metrics;
import org.bstats.charts.SimplePie;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Collections;
import java.util.stream.Stream;

/**
 * Pins configured items to hotbar slots and runs a command when they're clicked. Knows nothing about
 * other plugins: the command is just a command, whether it opens a menu, another plugin's GUI or a warp.
 */
public final class RoyalJoinPlugin extends JavaPlugin {

    // identifies the plugin, not the server, so it is fixed rather than configurable
    private static final int BSTATS_PLUGIN_ID = 33888;

    record ActiveConfig(Map<String, HotbarItem> defaults,
                                Map<String, Map<String, HotbarItem>> perWorld,
                                Map<String, Boolean> inheritsDefault,
                                Map<String, List<WorldPattern>> fileWorlds,
                                long betweenUsesMillis, int spamThreshold,
                                long spamWindowMillis, long lockoutSeconds,
                                String cooldownMessage, boolean debug,
                                int permissionCheckSeconds, boolean allowToggle) {

        /**
         * The worlds/ file a world uses, or null for config.yml: the file named after it, then a file
         * listing its exact name, then one with a matching {@code *}. Among equals the first by name wins.
         */
        String fileFor(String world) {
            String name = world.toLowerCase(Locale.ROOT);
            if (perWorld.containsKey(name) && !fileWorlds.containsKey(name)) {
                return name;
            }
            String byPattern = null;
            for (Map.Entry<String, List<WorldPattern>> file : fileWorlds.entrySet()) {
                for (WorldPattern pattern : file.getValue()) {
                    if (!pattern.matches(name)) {
                        continue;
                    }
                    if (pattern.exact()) {
                        return file.getKey();
                    }
                    if (byPattern == null) {
                        byPattern = file.getKey();
                    }
                }
            }
            return byPattern;
        }
    }

    public record ReloadResult(boolean success, String error) {}

    private ActiveConfig active = new ActiveConfig(Map.of(), Map.of(), Map.of(), Map.of(),
            400, 6, 3000, 5, "", false, 0, false);
    private boolean configured;
    private boolean refreshingItems;
    private ItemService itemService;
    private MessageManager messages;
    private final CooldownTracker cooldowns = new CooldownTracker();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        addNewSettings();
        this.messages = new MessageManager(this);
        this.itemService = new ItemService(this);
        // at startup there is no last-good config to keep, so a mistake skips only what it breaks
        ReloadResult initial = loadItems(true);
        if (!initial.success()) {
            getLogger().severe("No items are active until this is fixed and /royaljoin reload is run: "
                    + initial.error());
        }

        JoinListener listener = new JoinListener(this, itemService);
        getServer().getPluginManager().registerEvents(listener, this);
        SkyblockHook.register(this, listener, listener::reapplyNextTick);
        getServer().getScheduler().runTaskTimer(this, new ItemRefresher(this, itemService), 20L, 20L);

        RoyalJoinCommand command = new RoyalJoinCommand(this, messages);
        if (getCommand("royaljoin") != null) {
            getCommand("royaljoin").setExecutor(command);
            getCommand("royaljoin").setTabCompleter(command);
        }

        // Covers /reload and a mid-session install, where nobody will fire a join event.
        for (Player player : Bukkit.getOnlinePlayers()) {
            itemService.apply(player);
        }

        setupMetrics();
        getLogger().info("RoyalJoin enabled: " + itemCount() + " item(s) configured.");
    }

    // the items are the server's own, also when it removed them all
    private void addNewSettings() {
        ConfigFile file = ConfigFile.of(this, "config.yml").build();
        try {
            file.load();
        } catch (BadYamlException broken) {
            return;     // loadItems() says what is wrong with it
        }
        MissingKeys.in(file).leaveOut("items").applyAndLog();
    }

    // opting out is done globally in plugins/bStats/config.yml
    private void setupMetrics() {
        Metrics metrics = new Metrics(this, BSTATS_PLUGIN_ID);
        metrics.addCustomChart(new SimplePie("item_count", () -> String.valueOf(itemCount())));
        // per-world overrides are the feature most likely to be unused, so track whether anyone uses them
        metrics.addCustomChart(new SimplePie("per_world_items",
                () -> String.valueOf(!active.perWorld().isEmpty())));
        metrics.addCustomChart(new SimplePie("placeholderapi",
                () -> String.valueOf(Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI"))));
    }

    @Override
    public void onDisable() {
        // take our items back, or they stay behind as ordinary items to be duplicated, sold or dropped
        if (itemService != null) {
            for (Player player : Bukkit.getOnlinePlayers()) {
                itemService.clear(player);
            }
        }
    }

    /**
     * Re-read config.yml and worlds/*.yml. The whole candidate is validated before it replaces the live
     * configuration, so a rejected reload keeps the last-good one.
     */
    public ReloadResult reloadItems() {
        return loadItems(false);
    }

    private ReloadResult loadItems(boolean skipInvalid) {
        try {
            List<String> skipped = skipInvalid ? new ArrayList<>() : null;
            ActiveConfig candidate = loadCandidate(getDataFolder(), skipped);
            if (skipped != null) {
                for (String problem : skipped) {
                    getLogger().severe("Skipped at startup: " + problem
                            + ". Fix it and run /royaljoin reload.");
                }
            }
            active = candidate;
            configured = true;
            refreshingItems = Stream.concat(Stream.of(candidate.defaults()), candidate.perWorld().values().stream())
                    .flatMap(items -> items.values().stream()).anyMatch(item -> item.refreshSeconds() > 0);
            unhandledWarned.clear();
            cooldowns.configure(candidate.betweenUsesMillis(), candidate.spamThreshold(),
                    candidate.spamWindowMillis(), candidate.lockoutSeconds());
            ensureWorldFolder();
            warnSlotClashes(new ArrayList<>(candidate.defaults().values()), candidate.defaults().keySet(),
                    "config.yml");
            for (String world : candidate.perWorld().keySet()) {
                warnSlotClashes(itemsForKey(candidate, world), candidate.perWorld().get(world).keySet(),
                        "worlds/" + world + ".yml");
            }
            return new ReloadResult(true, null);
        } catch (ConfigException e) {
            if (!skipInvalid) {
                getLogger().warning("Reload rejected; keeping the last-good configuration: " + e.getMessage());
            }
            return new ReloadResult(false, e.getMessage());
        }
    }

    private final Set<String> unhandledWarned = new java.util.HashSet<>();

    /** True the first time an item's command goes unhandled since the last load. */
    boolean firstUnhandled(String id) {
        return unhandledWarned.add(id);
    }

    static ActiveConfig loadCandidate(File dataFolder) throws ConfigException {
        return loadCandidate(dataFolder, null);
    }

    /**
     * Build a candidate configuration. With {@code skipped} null any mistake rejects the whole candidate
     * (a reload keeps the last-good one); otherwise a broken item, file or setting is left out, its
     * problem added to {@code skipped}, and the rest still loads.
     */
    static ActiveConfig loadCandidate(File dataFolder, List<String> skipped) throws ConfigException {
        FileConfiguration main = loadYaml(new File(dataFolder, "config.yml"), "config.yml");
        Map<String, HotbarItem> defaults = new LinkedHashMap<>();
        Map<String, Map<String, HotbarItem>> perWorld = new LinkedHashMap<>();
        Map<String, Boolean> inheritsDefault = new LinkedHashMap<>();
        Map<String, List<WorldPattern>> fileWorlds = new LinkedHashMap<>();
        readItems(itemsSection(main, "config.yml"), defaults, "config.yml", skipped);

        long betweenUses = setting(skipped, 400L,
                () -> nonNegativeLong(main, "cooldown.between-uses-ms", 400, "config.yml"));
        int spamThreshold = setting(skipped, 6,
                () -> nonNegativeInt(main, "cooldown.spam-threshold", 6, "config.yml"));
        long spamWindow = setting(skipped, 3000L,
                () -> positiveLong(main, "cooldown.spam-window-ms", 3000, "config.yml"));
        long lockout = setting(skipped, 5L, () -> {
            long value = nonNegativeLong(main, "cooldown.lockout-seconds", 5, "config.yml");
            if (value > Long.MAX_VALUE / 1000L) {
                throw new ConfigException("config.yml: cooldown.lockout-seconds is too large");
            }
            return value;
        });
        String cooldownMessage = setting(skipped, bundledString("cooldown.message"),
                () -> stringValue(main, "cooldown.message", bundledString("cooldown.message"), "config.yml"));
        boolean debug = setting(skipped, false,
                () -> booleanValue(main, "settings.debug", false, "config.yml"));
        int permissionCheck = setting(skipped, 5,
                () -> nonNegativeInt(main, "settings.permission-check-seconds", 5, "config.yml"));
        boolean allowToggle = setting(skipped, false,
                () -> booleanValue(main, "settings.allow-toggle", false, "config.yml"));

        File folder = new File(dataFolder, "worlds");
        if (folder.isDirectory()) {
            File[] files = folder.listFiles((dir, name) -> name.toLowerCase(Locale.ROOT).endsWith(".yml"));
            if (files == null) {
                throw new ConfigException("worlds/: could not list configuration files");
            }
            java.util.Arrays.sort(files, java.util.Comparator.comparing(File::getName));
            for (File file : files) {
                String fileName = file.getName();
                if (fileName.startsWith("_")) continue;
                String world = fileName.substring(0, fileName.length() - 4).toLowerCase(Locale.ROOT);
                String source = "worlds/" + fileName;
                try {
                    if (perWorld.containsKey(world)) {
                        throw new ConfigException(source + ": duplicates world '" + world + "'");
                    }
                    FileConfiguration cfg = loadYaml(file, source);
                    // read first: if the rest of the file is broken, these are the worlds left without items
                    if (cfg.contains("worlds")) {
                        fileWorlds.put(world, WorldPattern.all(worldList(cfg, source)));
                    }
                    boolean inherit = booleanValue(cfg, "inherit-default", false, source);
                    Map<String, HotbarItem> loaded = new LinkedHashMap<>();
                    readItems(itemsSection(cfg, source), loaded, source, skipped);
                    perWorld.put(world, immutableOrdered(loaded));
                    inheritsDefault.put(world, inherit);
                } catch (ConfigException e) {
                    if (skipped == null) throw e;
                    skipped.add(e.getMessage() + " (its world gets no items; if the file has a worlds: list"
                            + " that couldn't be read either, those worlds use config.yml)");
                    // no items there rather than config.yml's: the file may exist to keep those out
                    if (perWorld.putIfAbsent(world, Map.of()) == null) {
                        inheritsDefault.put(world, false);
                    }
                }
            }
        }
        return new ActiveConfig(immutableOrdered(defaults), immutableOrdered(perWorld),
                immutableOrdered(inheritsDefault), immutableOrdered(fileWorlds),
                betweenUses, spamThreshold, spamWindow, lockout, cooldownMessage, debug,
                permissionCheck, allowToggle);
    }

    private static List<String> worldList(ConfigurationSection cfg, String source) throws ConfigException {
        if (!(cfg.get("worlds") instanceof List<?> values) || values.isEmpty()
                || values.stream().anyMatch(value -> !(value instanceof String))) {
            throw new ConfigException(source + ": worlds must be a list of world names");
        }
        return values.stream().map(String.class::cast).toList();
    }

    @FunctionalInterface
    private interface ConfigRead<T> {
        T read() throws ConfigException;
    }

    // a bad setting falls back to its default when skipping, and rejects the candidate otherwise
    private static <T> T setting(List<String> skipped, T fallback, ConfigRead<T> read) throws ConfigException {
        try {
            return read.read();
        } catch (ConfigException e) {
            if (skipped == null) throw e;
            skipped.add(e.getMessage() + " (using the default)");
            return fallback;
        }
    }

    private void ensureWorldFolder() {
        File folder = new File(getDataFolder(), "worlds");
        if (!folder.isDirectory() && folder.mkdirs()) {
            saveResource("worlds/_example.yml", false);
        }
    }

    private static ConfigurationSection itemsSection(ConfigurationSection cfg, String source)
            throws ConfigException {
        if (!cfg.contains("items")) return null;
        ConfigurationSection section = cfg.getConfigurationSection("items");
        if (section == null) throw new ConfigException(source + ": items must be a section");
        return section;
    }

    private static <K, V> Map<K, V> immutableOrdered(Map<K, V> source) {
        return Collections.unmodifiableMap(new LinkedHashMap<>(source));
    }

    private static FileConfiguration loadYaml(File file, String source) throws ConfigException {
        YamlConfiguration cfg = new YamlConfiguration();
        try {
            cfg.load(file);
            return cfg;
        } catch (IOException | InvalidConfigurationException e) {
            throw new ConfigException(source + ": " + e.getMessage(), e);
        }
    }

    private static void readItems(ConfigurationSection section, Map<String, HotbarItem> into, String source,
                                  List<String> skipped) throws ConfigException {
        if (section == null) {
            return;
        }
        for (String id : section.getKeys(false)) {
            try {
                ConfigurationSection entry = section.getConfigurationSection(id);
                if (entry == null) {
                    throw new ConfigException(source + ": item '" + id + "' must be a section");
                }
                try {
                    into.put(id, HotbarItem.load(id, entry));
                } catch (ConfigException e) {
                    throw new ConfigException(source + ": " + e.getMessage(), e);
                }
            } catch (ConfigException e) {
                if (skipped == null) throw e;
                skipped.add(e.getMessage());
            }
        }
    }

    /** The items a world should show: its own file if it has one, otherwise the defaults. */
    public List<HotbarItem> itemsFor(World world) {
        if (world == null) {
            return new ArrayList<>(active.defaults().values());
        }
        return itemsForKey(active, active.fileFor(world.getName()));
    }

    private List<HotbarItem> itemsForKey(ActiveConfig config, String key) {
        Map<String, HotbarItem> specific = key == null ? null : config.perWorld().get(key);
        if (specific == null) {
            return new ArrayList<>(config.defaults().values());
        }
        if (!config.inheritsDefault().getOrDefault(key, false)) {
            return new ArrayList<>(specific.values());
        }
        // inherit-default: the world's own entries win where ids collide.
        Map<String, HotbarItem> merged = new LinkedHashMap<>(config.defaults());
        merged.putAll(specific);
        return new ArrayList<>(merged.values());
    }

    // only warns: items limited by permission or world may never meet; when they do, one wins the slot
    private void warnSlotClashes(List<HotbarItem> items, Set<String> ownIds, String source) {
        Map<List<Integer>, String> bySlot = new HashMap<>();
        for (HotbarItem item : items) {
            // different priorities mean the owner has already said which one wins
            String earlier = bySlot.putIfAbsent(List.of(item.slot(), item.priority()), item.id());
            // Only report clashes this file is part of; config.yml's own are reported once, for config.yml.
            if (earlier != null && (ownIds.contains(earlier) || ownIds.contains(item.id()))) {
                getLogger().warning("Items '" + earlier + "' and '" + item.id() + "' (" + source + ") are both"
                        + " in slot " + (item.slot() + 1) + ". A player who qualifies for both gets only the one"
                        + " listed later. Give one a different slot, or a priority if that is what you want.");
            }
        }
    }

    /**
     * Look up an item by id for the world a player is in, so per-world overrides win. Agrees with
     * {@link #itemsFor}: a world whose file doesn't inherit the defaults doesn't see them here either.
     */
    public HotbarItem item(World world, String id) {
        if (world != null) {
            String key = active.fileFor(world.getName());
            Map<String, HotbarItem> specific = key == null ? null : active.perWorld().get(key);
            if (specific != null) {
                HotbarItem own = specific.get(id);
                if (own != null || !active.inheritsDefault().getOrDefault(key, false)) {
                    return own;
                }
            }
        }
        return active.defaults().get(id);
    }

    public int itemCount() {
        return active.defaults().size() + active.perWorld().values().stream().mapToInt(Map::size).sum();
    }

    /** False until a configuration has loaded; before that nobody's items may be added or taken away. */
    boolean configured() {
        return configured;
    }

    int permissionCheckSeconds() {
        return active.permissionCheckSeconds();
    }

    public boolean allowToggle() {
        return active.allowToggle();
    }

    boolean hasRefreshingItems() {
        return refreshingItems;
    }

    public MessageManager messages() {
        return messages;
    }

    public boolean debug() {
        return active.debug();
    }

    public String cooldownMessage() { return active.cooldownMessage(); }

    private static long nonNegativeLong(ConfigurationSection cfg, String path, long fallback, String source)
            throws ConfigException {
        long value = longValue(cfg, path, fallback, source);
        if (value < 0) throw new ConfigException(source + ": " + path + " must be non-negative");
        return value;
    }

    private static long positiveLong(ConfigurationSection cfg, String path, long fallback, String source)
            throws ConfigException {
        long value = longValue(cfg, path, fallback, source);
        if (value < 1) throw new ConfigException(source + ": " + path + " must be at least 1");
        return value;
    }

    private static int nonNegativeInt(ConfigurationSection cfg, String path, int fallback, String source)
            throws ConfigException {
        long value = longValue(cfg, path, fallback, source);
        if (value < 0 || value > Integer.MAX_VALUE) {
            throw new ConfigException(source + ": " + path + " must be between 0 and " + Integer.MAX_VALUE);
        }
        return (int) value;
    }

    private static long longValue(ConfigurationSection cfg, String path, long fallback, String source)
            throws ConfigException {
        if (!cfg.contains(path)) return fallback;
        Object raw = cfg.get(path);
        if (!(raw instanceof Number number)) {
            throw new ConfigException(source + ": " + path + " must be an integer");
        }
        double decimal = number.doubleValue();
        long value = number.longValue();
        if (!Double.isFinite(decimal) || decimal != value) {
            throw new ConfigException(source + ": " + path + " must be an integer");
        }
        return value;
    }

    private static boolean booleanValue(ConfigurationSection cfg, String path, boolean fallback, String source)
            throws ConfigException {
        if (!cfg.contains(path)) return fallback;
        Object raw = cfg.get(path);
        if (!(raw instanceof Boolean value)) {
            throw new ConfigException(source + ": " + path + " must be true or false");
        }
        return value;
    }

    // the jar's config.yml is the one copy of the default text; only single keys are taken from it,
    // so a server that removed its items section doesn't get the example items back
    static String bundledString(String path) {
        try (InputStream in = RoyalJoinPlugin.class.getResourceAsStream("/config.yml")) {
            if (in == null) {
                throw new IllegalStateException("config.yml is missing from the jar");
            }
            return YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8))
                    .getString(path, "");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String stringValue(ConfigurationSection cfg, String path, String fallback, String source)
            throws ConfigException {
        if (!cfg.contains(path)) return fallback;
        Object raw = cfg.get(path);
        if (!(raw instanceof String value)) {
            throw new ConfigException(source + ": " + path + " must be text");
        }
        return value;
    }

    public CooldownTracker cooldowns() {
        return cooldowns;
    }

    public ItemService itemService() {
        return itemService;
    }
}
