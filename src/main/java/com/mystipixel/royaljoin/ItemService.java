package com.mystipixel.royaljoin;

import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.persistence.PersistentDataType;

import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/** Puts configured items where they belong, and recognises them again afterwards. */
public final class ItemService {

    private final RoyalJoinPlugin plugin;
    private final NamespacedKey key;
    private final NamespacedKey hiddenKey;

    public ItemService(RoyalJoinPlugin plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin, "item-id");
        this.hiddenKey = new NamespacedKey(plugin, "hidden");
    }

    public NamespacedKey key() {
        return key;
    }

    /** The configured id stamped on a stack, or null if it isn't one of ours. */
    public String idOf(ItemStack stack) {
        if (stack == null || !stack.hasItemMeta()) {
            return null;
        }
        // the read-only view: called on every click and interact, and getItemMeta() copies the whole meta
        return stack.getPersistentDataContainer().get(key, PersistentDataType.STRING);
    }

    public boolean isOurs(ItemStack stack) {
        return idOf(stack) != null;
    }

    /**
     * Bring a player's hotbar in line with the config: give what they should have and take back anything
     * of ours they shouldn't. Idempotent, so it never creates duplicates.
     * Returns false when a full inventory left no room to do it.
     */
    public boolean apply(Player player) {
        if (!plugin.configured()) {
            return true;
        }
        PlayerInventory inv = player.getInventory();
        Map<Integer, HotbarItem> winners = wantedBySlot(player);
        Set<Integer> reserved = new HashSet<>(winners.keySet());
        Map<Integer, ItemStack> replacements = new LinkedHashMap<>();
        winners.forEach((slot, item) -> replacements.put(slot, item.build(key, player)));

        int storageSize = inv.getStorageContents().length;
        ItemStack[] candidate = plan(inv.getContents(), storageSize, reserved, this::isOurs, replacements);
        if (candidate == null) {
            if (fullInventoryWarned.add(player.getUniqueId())) {
                plugin.getLogger().warning(player.getName() + "'s inventory is too full to make room in the"
                        + " RoyalJoin slot(s), so their items were not given. They get them once there is room.");
                plugin.messages().send(player, "inventory-full");
            }
            applied.put(player.getUniqueId(), NO_ROOM);
            return false;
        }
        fullInventoryWarned.remove(player.getUniqueId());
        applied.put(player.getUniqueId(), idsOf(winners));
        // an unlocked copy held on the cursor isn't in the contents, and would come back as a second one
        if (isOurs(player.getItemOnCursor())) {
            player.setItemOnCursor(null);
        }
        inv.setContents(candidate);
        return true;
    }

    // the item each slot should hold for this player right now
    private Map<Integer, HotbarItem> wantedBySlot(Player player) {
        if (plugin.allowToggle() && isHidden(player)) {
            return Map.of();
        }
        List<HotbarItem> wanted = new ArrayList<>();
        // config order, so a shared slot resolves the same way every time
        for (HotbarItem item : plugin.itemsFor(player.getWorld())) {
            if (item.appliesTo(player)) {
                wanted.add(item);
            }
        }
        return winnersBySlot(wanted);
    }

    private static Set<String> idsOf(Map<Integer, HotbarItem> winners) {
        Set<String> ids = new HashSet<>();
        winners.values().forEach(item -> ids.add(item.id()));
        return ids;
    }

    // never equal to a real set of ids, so the next check tries again whatever is wanted by then
    private static final Set<String> NO_ROOM = Set.of("");

    // the ids each player was last given, or NO_ROOM
    private final Map<java.util.UUID, Set<String>> applied = new java.util.HashMap<>();

    /**
     * Apply again if this player now qualifies for other items than they were given. Compares what they
     * should have, not what they carry: a plugin that emptied the inventory on purpose is left alone.
     */
    void applyIfChanged(Player player) {
        Set<String> last = applied.get(player.getUniqueId());
        if (last != null && !last.equals(idsOf(wantedBySlot(player)))) {
            apply(player);
        }
    }

    /** Rewrite the items due this second, where they are, and only when something in them changed. */
    void refreshText(Player player, long seconds) {
        PlayerInventory inv = player.getInventory();
        for (HotbarItem item : plugin.itemsFor(player.getWorld())) {
            // offset per player, so a full server doesn't resolve everyone's placeholders in one tick
            if (item.refreshSeconds() <= 0
                    || (seconds + (player.getUniqueId().hashCode() & 0xffff)) % item.refreshSeconds() != 0) {
                continue;
            }
            for (int i = 0; i < inv.getSize(); i++) {
                ItemStack current = inv.getItem(i);
                if (item.id().equals(idOf(current))) {
                    ItemStack fresh = item.build(key, player);
                    if (!fresh.isSimilar(current)) {
                        inv.setItem(i, fresh);
                    }
                    break;
                }
            }
        }
    }

    /** Whether the player switched their items off with {@code /royaljoin toggle}. */
    boolean isHidden(Player player) {
        return player.getPersistentDataContainer().has(hiddenKey, PersistentDataType.BYTE);
    }

    /** Flip the player's own switch and apply it. Returns whether their items are now hidden. */
    public boolean toggle(Player player) {
        boolean hide = !isHidden(player);
        if (hide) {
            player.getPersistentDataContainer().set(hiddenKey, PersistentDataType.BYTE, (byte) 1);
        } else {
            player.getPersistentDataContainer().remove(hiddenKey);
        }
        apply(player);
        return hide;
    }

    // once per player until a refresh works or they leave, or every world change would log it again
    private final Set<java.util.UUID> fullInventoryWarned = new HashSet<>();

    public void forget(Player player) {
        fullInventoryWarned.remove(player.getUniqueId());
        applied.remove(player.getUniqueId());
    }

    /**
     * One item per slot. When several apply to the same slot, the highest {@code priority} wins, and on a
     * tie the one listed later wins: a world file's items come after config.yml's, and a permission item
     * is usually written after the item everyone gets. The others are simply not given.
     */
    static Map<Integer, HotbarItem> winnersBySlot(Iterable<HotbarItem> items) {
        Map<Integer, HotbarItem> winners = new LinkedHashMap<>();
        for (HotbarItem item : items) {
            HotbarItem current = winners.get(item.slot());
            if (current == null || item.priority() >= current.priority()) {
                winners.put(item.slot(), item);
            }
        }
        return winners;
    }

    static ItemStack[] plan(ItemStack[] original, int storageSize, Set<Integer> reserved,
                            Predicate<ItemStack> owned, Map<Integer, ItemStack> replacements) {
        ItemStack[] candidate = cloneContents(original);
        for (int i = 0; i < candidate.length; i++) {
            if (owned.test(candidate[i])) candidate[i] = null;
        }
        List<ItemStack> displaced = new ArrayList<>();
        for (int slot : reserved) {
            ItemStack existing = candidate[slot];
            if (existing != null && !existing.getType().isAir()) {
                displaced.add(existing);
            }
            candidate[slot] = null;
        }
        for (ItemStack stack : displaced) {
            if (!relocate(candidate, storageSize, reserved, stack)) {
                return null;
            }
        }
        replacements.forEach((slot, stack) -> candidate[slot] = stack.clone());
        return candidate;
    }

    private static ItemStack[] cloneContents(ItemStack[] original) {
        ItemStack[] copy = new ItemStack[original.length];
        for (int i = 0; i < original.length; i++) {
            copy[i] = original[i] == null ? null : original[i].clone();
        }
        return copy;
    }

    static boolean relocate(ItemStack[] contents, int storageSize, Set<Integer> reserved, ItemStack original) {
        ItemStack remaining = original.clone();
        for (int i = 0; i < storageSize && remaining.getAmount() > 0; i++) {
            ItemStack present = contents[i];
            if (reserved.contains(i) || present == null || !present.isSimilar(remaining)) {
                continue;
            }
            int room = present.getMaxStackSize() - present.getAmount();
            if (room > 0) {
                int moved = Math.min(room, remaining.getAmount());
                present.setAmount(present.getAmount() + moved);
                remaining.setAmount(remaining.getAmount() - moved);
            }
        }
        for (int i = 0; i < storageSize && remaining.getAmount() > 0; i++) {
            if (!reserved.contains(i) && (contents[i] == null || contents[i].getType().isAir())) {
                contents[i] = remaining.clone();
                remaining.setAmount(0);
            }
        }
        return remaining.getAmount() == 0;
    }

    /** Remove every item this plugin owns from a player, e.g. on disable so nothing is left behind. */
    public void clear(Player player) {
        Inventory inv = player.getInventory();
        for (int i = 0; i < inv.getSize(); i++) {
            if (isOurs(inv.getItem(i))) {
                inv.setItem(i, null);
            }
        }
    }

}
