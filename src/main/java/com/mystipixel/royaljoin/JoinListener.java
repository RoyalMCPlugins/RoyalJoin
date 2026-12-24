package com.mystipixel.royaljoin;

import com.mystipixel.royaljoin.util.Papi;
import com.mystipixel.royaljoin.util.Text;
import com.destroystokyo.paper.event.player.PlayerReadyArrowEvent;
import io.papermc.paper.event.player.PlayerPickItemEvent;
import org.bukkit.Bukkit;
import org.bukkit.entity.AbstractVillager;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.entity.Vehicle;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.CraftingInventory;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Keeps configured items where they belong, and turns a click into a command. World change also fires
 * when another plugin moves a player between worlds (a skyblock profile swap, a portal), so re-applying
 * there keeps the items without knowing about those plugins.
 */
public final class JoinListener implements Listener {

    private final RoyalJoinPlugin plugin;
    private final ItemService items;

    public JoinListener(RoyalJoinPlugin plugin, ItemService items) {
        this.plugin = plugin;
        this.items = items;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        // next tick: plugins that restore or clear inventories on join would otherwise overwrite us
        reapplyNextTick(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent event) {
        reapplyNextTick(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorldChange(PlayerChangedWorldEvent event) {
        reapplyNextTick(event.getPlayer());
    }

    void reapplyNextTick(Player player) {
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (player.isOnline()) {
                items.apply(player);
            }
        });
    }

    // respawn hands out fresh copies, so strip ours from the drops; LOWEST so it runs before grave plugins
    @EventHandler(priority = EventPriority.LOWEST)
    public void onDeath(PlayerDeathEvent event) {
        Iterator<ItemStack> it = event.getDrops().iterator();
        while (it.hasNext()) {
            if (items.isOurs(it.next())) {
                it.remove();
            }
        }
    }

    // a copy that ends up on the ground anyway (another plugin found no room for it) is an extra one
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onItemSpawn(ItemSpawnEvent event) {
        if (items.isOurs(event.getEntity().getItemStack())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        plugin.cooldowns().forget(event.getPlayer());   // keep the tracker bounded
        items.forget(event.getPlayer());
        swingExpected.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        if (locked(player, event.getCurrentItem()) || locked(player, event.getCursor())) {
            event.setCancelled(true);
            return;
        }
        // Number-key swaps move the hotbar slot's contents without the item being "current".
        if (event.getClick() == ClickType.NUMBER_KEY
                && locked(player, player.getInventory().getItem(event.getHotbarButton()))) {
            event.setCancelled(true);
            return;
        }
        if (leavesPlayerInventory(event, player)) {
            event.setCancelled(true);
        }
    }

    // Applies to unlocked items too: apply only sees the player's own inventory, so a copy left anywhere
    // else (a chest, the crafting grid, a bundle) is a free extra one once the next apply hands out another.
    private boolean leavesPlayerInventory(InventoryClickEvent event, Player player) {
        ItemStack cursor = event.getCursor();
        ItemStack current = event.getCurrentItem();
        if (isIntoBundle(event.getAction()) && (items.isOurs(cursor) || items.isOurs(current))) {
            return true;
        }
        InventoryView view = event.getView();
        int raw = event.getRawSlot();
        if (raw == InventoryView.OUTSIDE) {
            return items.isOurs(cursor);
        }
        boolean inTop = raw >= 0 && raw < view.getTopInventory().getSize();
        if (inTop) {
            if (items.isOurs(cursor)) {
                return true;
            }
            return switch (event.getClick()) {
                case NUMBER_KEY -> items.isOurs(player.getInventory().getItem(event.getHotbarButton()));
                case SWAP_OFFHAND -> items.isOurs(player.getInventory().getItemInOffHand());
                default -> false;
            };
        }
        return event.getAction() == InventoryAction.MOVE_TO_OTHER_INVENTORY
                && items.isOurs(current)
                && !isOwnInventoryView(view.getTopInventory());
    }

    // the player's own inventory screen has the 2x2 grid on top, and shift-click never moves items into it
    private static boolean isOwnInventoryView(Inventory top) {
        return top instanceof CraftingInventory && top.getSize() == 5;
    }

    private static boolean isIntoBundle(InventoryAction action) {
        return action == InventoryAction.PICKUP_ALL_INTO_BUNDLE
                || action == InventoryAction.PICKUP_SOME_INTO_BUNDLE
                || action == InventoryAction.PLACE_ALL_INTO_BUNDLE
                || action == InventoryAction.PLACE_SOME_INTO_BUNDLE;
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onDrag(InventoryDragEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        ItemStack dragged = event.getOldCursor();
        if (locked(player, dragged)) {
            event.setCancelled(true);
            return;
        }
        if (items.isOurs(dragged)) {
            int topSize = event.getView().getTopInventory().getSize();
            if (event.getRawSlots().stream().anyMatch(raw -> raw < topSize)) {
                event.setCancelled(true);
            }
        }
    }

    // a copy used up in a recipe comes back at the next apply, so it would be a free ingredient
    @EventHandler(priority = EventPriority.LOW)
    public void onPrepareCraft(PrepareItemCraftEvent event) {
        CraftingInventory grid = event.getInventory();
        for (ItemStack ingredient : grid.getMatrix()) {
            if (items.isOurs(ingredient)) {
                grid.setResult(null);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        if (items.isOurs(event.getItemDrop().getItemStack())) {
            event.setCancelled(true);
            expectSwing(event.getPlayer());
        }
    }

    // the drop key and opening a block also swing the arm, which can arrive as a left click
    private static final long SWING_MILLIS = 150;
    private final Map<UUID, Long> swingExpected = new HashMap<>();

    private void expectSwing(Player player) {
        swingExpected.put(player.getUniqueId(), System.currentTimeMillis());
    }

    private boolean onlyASwing(PlayerInteractEvent event) {
        Long at = swingExpected.get(event.getPlayer().getUniqueId());
        return at != null && event.getAction().isLeftClick()
                && System.currentTimeMillis() - at < SWING_MILLIS;
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onSwapHands(PlayerSwapHandItemsEvent event) {
        if (locked(event.getPlayer(), event.getMainHandItem())
                || locked(event.getPlayer(), event.getOffHandItem())) {
            event.setCancelled(true);
        }
    }

    // Entity clicks don't fire PlayerInteractEvent. Most entities that react to a held item take it:
    // animals eat it, piglins barter for it, cows fill a bucket, frames and allays hold it. Players,
    // villagers, NPCs, click hitboxes and vehicles must stay usable with the selector in hand.
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        ItemStack held = event.getPlayer().getInventory().getItem(event.getHand());
        if (!items.isOurs(held)) {
            return;
        }
        if (!keepsItemUsable(event.getRightClicked(), held.getType())) {
            event.setCancelled(true);
        }
    }

    static boolean keepsItemUsable(Entity target, org.bukkit.Material held) {
        if (target instanceof Player || target instanceof AbstractVillager
                || target instanceof Mannequin || target instanceof Interaction) {
            return true;
        }
        // Citizens and most NPC plugins tag their entities this way
        if (target.hasMetadata("NPC")) {
            return true;
        }
        if (!(target instanceof Vehicle)) {
            return false;
        }
        // boats and minecarts take nothing; a horse, camel or strider stays ridable unless the item is
        // something a mount eats or wears
        return !(target instanceof LivingEntity) || !mountMayTake(held);
    }

    private static final java.util.Set<String> MOUNT_ITEMS = java.util.Set.of("WHEAT", "HAY_BLOCK", "SUGAR",
            "SADDLE", "CHEST", "BUCKET", "WATER_BUCKET", "LEAD", "CARROT_ON_A_STICK",
            "WARPED_FUNGUS_ON_A_STICK", "WARPED_FUNGUS", "SNOWBALL");

    static boolean mountMayTake(org.bukkit.Material held) {
        if (held == null) {
            return true;
        }
        String name = held.name();
        return MOUNT_ITEMS.contains(name) || name.endsWith("_CARPET") || name.endsWith("_ARMOR")
                || name.endsWith("_HARNESS") || isEdible(held);
    }

    private static boolean isEdible(org.bukkit.Material held) {
        try {
            return held.isEdible();
        } catch (RuntimeException | LinkageError e) {
            return true; // no registry (unit tests): the safe answer
        }
    }

    // Pick-block (middle click) swaps the picked stack into a hotbar slot and moves that slot's item into
    // the main inventory, where a locked item could never be moved back. Vanilla only lands on an
    // occupied slot when the hotbar has no empty one, so steer it to another slot instead.
    // HIGHEST, so the slot checked here is the one the pick really uses after other plugins' changes
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPickItem(PlayerPickItemEvent event) {
        Player player = event.getPlayer();
        PlayerInventory inv = player.getInventory();
        int source = event.getSourceSlot();
        if (source >= 0 && source < inv.getSize() && locked(player, inv.getItem(source))) {
            event.setCancelled(true);
            return;
        }
        if (source >= 0 && source < HOTBAR_SIZE) {
            return; // already on the hotbar: vanilla only changes the selected slot
        }
        int target = event.getTargetSlot();
        if (target < 0 || target >= HOTBAR_SIZE || !locked(player, inv.getItem(target))) {
            return;
        }
        int other = otherPickSlot(player, inv, target);
        if (other < 0) {
            event.setCancelled(true);
        } else {
            event.setTargetSlot(other);
        }
    }

    private static final int HOTBAR_SIZE = 9;

    // empty first, then the first slot after the target that holds nothing locked, as vanilla would
    private int otherPickSlot(Player player, PlayerInventory inv, int target) {
        for (int i = 0; i < HOTBAR_SIZE; i++) {
            ItemStack stack = inv.getItem(i);
            if (stack == null || stack.isEmpty()) {
                return i;
            }
        }
        for (int step = 1; step < HOTBAR_SIZE; step++) {
            int slot = (target + step) % HOTBAR_SIZE;
            if (!locked(player, inv.getItem(slot))) {
                return slot;
            }
        }
        return -1;
    }

    // a pinned arrow (or firework) must not be fired: skipping it here makes the bow look for other ammo
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onReadyArrow(PlayerReadyArrowEvent event) {
        if (items.isOurs(event.getArrow())) {
            event.setCancelled(true);
        }
    }

    // second line of defence, in case another plugin hands the bow its ammunition directly
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onShootBow(EntityShootBowEvent event) {
        if (event.getEntity() instanceof Player && items.isOurs(event.getConsumable())) {
            event.setCancelled(true);
        }
    }

    // armor stands have their own event for taking an item from a player's hand
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onArmorStand(PlayerArmorStandManipulateEvent event) {
        if (items.isOurs(event.getPlayerItem())) {
            event.setCancelled(true);
        }
    }

    // resolved against the player's world, since a world file can redefine the same id
    private boolean locked(Player player, ItemStack stack) {
        String id = items.idOf(stack);
        if (id == null) {
            return false;
        }
        HotbarItem item = plugin.item(player.getWorld(), id);
        // tagged but no longer configured: keep it locked so it can't be stashed or sold
        return item == null || item.locked();
    }

    // not ignoreCancelled: protection plugins (WorldGuard in a hub) cancel interacts, and our item
    // places or breaks nothing, so acting on a cancelled event is safe
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInteract(PlayerInteractEvent event) {
        // The event fires once per hand; without this the command would run twice per click.
        if (event.getHand() != EquipmentSlot.HAND) {
            // an unlocked item can sit in the off-hand; don't let it be placed, eaten or thrown from there
            if (items.isOurs(event.getItem())) {
                event.setUseItemInHand(Event.Result.DENY);
                // with an empty main hand the click falls through to the off-hand, and a pot, lectern
                // or composter would take the copy
                if (event.getClickedBlock() != null
                        && takesHeldItem(event.getClickedBlock().getType(), event.getItem().getType())) {
                    event.setUseInteractedBlock(Event.Result.DENY);
                }
            }
            return;
        }
        String id = items.idOf(event.getItem());
        if (id == null) {
            return;
        }
        if (plugin.debug()) {
            plugin.getLogger().info("[debug] " + event.getPlayer().getName() + " " + event.getAction()
                    + " with '" + id + "' (cancelled=" + event.isCancelled() + ")");
        }
        Player player = event.getPlayer();
        HotbarItem item = plugin.item(player.getWorld(), id);
        if (item == null) {
            // ours, but no longer applies here (removed, or a world that doesn't inherit it): swap it out
            event.setCancelled(true);
            reapplyNextTick(player);
            return;
        }
        boolean right = event.getAction().isRightClick();
        if (item.openBlocks() && opensBlock(event)) {
            expectSwing(player);
            event.setUseItemInHand(Event.Result.DENY);
            return;
        }
        List<ItemAction> actions = right || event.getAction().isLeftClick()
                ? item.actions(HotbarItem.Trigger.of(right, player.isSneaking())) : List.of();
        if (actions.isEmpty()) {
            // Still cancel, so a locked item can't place a block or break one.
            if (item.locked()) {
                event.setCancelled(true);
            } else {
                // a placed, eaten or thrown copy is replaced at the next apply
                event.setUseItemInHand(Event.Result.DENY);
                // but a block that takes the held item (a pot, shelf, lectern...) would keep a copy in
                // the world, so don't let the click use those; doors and chests still open
                if (event.getClickedBlock() != null
                        && takesHeldItem(event.getClickedBlock().getType(), event.getItem().getType())) {
                    event.setUseInteractedBlock(Event.Result.DENY);
                }
            }
            return;
        }
        event.setCancelled(true);
        if (onlyASwing(event)) {
            return;
        }

        // re-check at click time: a player who just lost the permission still holds the item until the
        // next apply, and it must not keep working (especially an as-console one)
        if (!item.appliesTo(player)) {
            if (plugin.debug()) {
                plugin.getLogger().info("[debug] " + player.getName() + " no longer qualifies for '" + id
                        + "'; taking it back.");
            }
            reapplyNextTick(player);
            return;
        }

        CooldownTracker.Result gate = plugin.cooldowns().check(player);
        if (gate != CooldownTracker.Result.ALLOW) {
            // message only when the lockout trips, or an auto-clicker becomes chat spam
            if (gate == CooldownTracker.Result.LOCKED_OUT_NOW) {
                String message = plugin.cooldownMessage();
                if (message != null && !message.isBlank()) {
                    player.sendMessage(Text.chat(message.replace("%seconds%",
                            String.valueOf(plugin.cooldowns().secondsRemaining(player)))));
                }
            }
            if (plugin.debug()) {
                plugin.getLogger().info("[debug] " + player.getName() + " blocked by rate limit: " + gate);
            }
            return;
        }

        long wait = plugin.cooldowns().checkItem(player, id, item.cooldownSeconds());
        if (wait > 0) {
            plugin.messages().send(player, "item-cooldown", "seconds", String.valueOf(wait));
            return;
        }
        for (ItemAction action : actions) {
            if (!player.isOnline()) {
                return;                          // an earlier command kicked them or sent them elsewhere
            }
            run(player, id, action);
        }
    }

    private void run(Player player, String id, ItemAction action) {
        if (action.type() == ItemAction.Type.SOUND) {
            player.playSound(action.sound(), net.kyori.adventure.sound.Sound.Emitter.self());
            return;
        }
        String text = Papi.apply(player, action.text().replace("%player%", player.getName()));
        if (action.type() == ItemAction.Type.MESSAGE) {
            player.sendMessage(Text.chat(text));
            return;
        }
        boolean handled = action.type() == ItemAction.Type.CONSOLE_COMMAND
                ? Bukkit.dispatchCommand(Bukkit.getConsoleSender(), text)
                : player.performCommand(text);
        if (plugin.debug()) {
            plugin.getLogger().info("[debug] ran '/" + text + "' for " + player.getName()
                    + " -> " + (handled ? "handled" : "NOT handled (unknown command or no permission)"));
        } else if (!handled && plugin.firstUnhandled(id + " " + action.text())) {
            // once per command until the next reload: a fresh install's /menu that nothing registers would
            // otherwise look like an item that does nothing
            plugin.getLogger().warning("Item '" + id + "' ran '/" + text + "' for " + player.getName()
                    + ", but it did not succeed: no plugin provides it, the player may not use it, or it"
                    + " answered with its usage. Check the command by running it as that player.");
        }
    }

    private static final java.util.Set<String> OPENABLE = java.util.Set.of("BARREL", "CRAFTING_TABLE", "FURNACE",
            "BLAST_FURNACE", "SMOKER", "ENCHANTING_TABLE", "BREWING_STAND", "HOPPER", "DISPENSER", "DROPPER",
            "CRAFTER", "BEACON", "LOOM", "STONECUTTER", "GRINDSTONE", "SMITHING_TABLE", "CARTOGRAPHY_TABLE",
            "LEVER", "BELL");

    // a sneaking player never opens a block, and one a protection plugin already refused stays shut
    private static boolean opensBlock(PlayerInteractEvent event) {
        return event.getAction() == Action.RIGHT_CLICK_BLOCK && event.getClickedBlock() != null
                && !event.getPlayer().isSneaking()
                && event.useInteractedBlock() != Event.Result.DENY
                && isOpenable(event.getClickedBlock().getType());
    }

    static boolean isOpenable(org.bukkit.Material type) {
        String name = type.name();
        if (name.startsWith("IRON_")) {
            return false;                        // iron doors and trapdoors need redstone
        }
        return OPENABLE.contains(name) || name.endsWith("CHEST") || name.endsWith("SHULKER_BOX")
                || name.endsWith("ANVIL") || name.endsWith("_BUTTON") || name.endsWith("_DOOR")
                || name.endsWith("_TRAPDOOR") || name.endsWith("_FENCE_GATE") || name.endsWith("_BED");
    }

    // blocks a right-click puts any held item into; by name, so names a server version lacks are skipped
    private static final java.util.Set<String> ITEM_HOLDERS = java.util.Set.of("DECORATED_POT", "LECTERN",
            "CHISELED_BOOKSHELF", "JUKEBOX", "COMPOSTER", "FLOWER_POT", "CAMPFIRE", "SOUL_CAMPFIRE");

    static boolean takesHeldItem(org.bukkit.Material type) {
        return takesHeldItem(type, null);
    }

    /**
     * Whether right-clicking this block can keep the held item. Some blocks only take one kind of item
     * (a cake takes a candle, an anchor glowstone), so for those the held material decides, and a nether
     * star in the off-hand still lets the player eat the cake. A null held material means unknown.
     */
    static boolean takesHeldItem(org.bukkit.Material type, org.bukkit.Material held) {
        if (type == null) {
            return false;
        }
        String name = type.name();
        // shelves (1.21.9+) come in every wood type
        if (ITEM_HOLDERS.contains(name) || name.endsWith("_SHELF") || name.startsWith("POTTED_")) {
            return true;
        }
        String item = held == null ? null : held.name();
        return switch (name) {
            case "CAKE" -> item == null || item.endsWith("CANDLE");
            case "RESPAWN_ANCHOR" -> item == null || item.equals("GLOWSTONE");
            case "VAULT", "OMINOUS_VAULT" -> item == null || item.endsWith("TRIAL_KEY");
            case "BEEHIVE", "BEE_NEST" -> item == null || item.equals("GLASS_BOTTLE");
            default -> name.endsWith("CAULDRON") && (item == null || item.endsWith("BUCKET")
                    || item.equals("GLASS_BOTTLE") || item.endsWith("POTION"));
        };
    }
}
