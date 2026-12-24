package com.mystipixel.royaljoin;

import com.destroystokyo.paper.event.player.PlayerReadyArrowEvent;
import io.papermc.paper.event.player.PlayerPickItemEvent;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Boat;
import org.bukkit.entity.Cow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Horse;
import org.bukkit.entity.Piglin;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;
import org.bukkit.event.Event;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

// Ways the pinned item could leave its slot or be used up that the click and drag handlers don't see.
class ItemProtectionTest {

    private RoyalJoinPlugin plugin;
    private ItemService items;
    private JoinListener listener;
    private Player player;
    private PlayerInventory inventory;
    private HotbarItem locked;
    private ItemStack star;

    @BeforeEach
    void setUp() {
        plugin = mock(RoyalJoinPlugin.class);
        items = mock(ItemService.class);
        listener = new JoinListener(plugin, items);
        player = mock(Player.class);
        inventory = mock(PlayerInventory.class);
        World world = mock(World.class);
        when(player.getWorld()).thenReturn(world);
        when(player.getInventory()).thenReturn(inventory);
        when(inventory.getSize()).thenReturn(41);

        locked = mock(HotbarItem.class);
        when(locked.locked()).thenReturn(true);
        when(plugin.item(world, "menu")).thenReturn(locked);

        star = stack(Material.NETHER_STAR);
        when(items.idOf(star)).thenReturn("menu");
        when(items.isOurs(star)).thenReturn(true);
    }

    // J1: a full hotbar with the star selected, picking a block carried in the main inventory
    @Test
    void pickBlockOntoTheLockedSlotGoesToAnotherSlot() {
        fillHotbar();
        when(inventory.getItem(8)).thenReturn(star);
        PlayerPickItemEvent event = pick(20, 8);
        listener.onPickItem(event);
        verify(event).setTargetSlot(0);
        verify(event, never()).setCancelled(true);
    }

    @Test
    void pickBlockUsesAnEmptySlotFirst() {
        fillHotbar();
        when(inventory.getItem(8)).thenReturn(star);
        when(inventory.getItem(4)).thenReturn(null);
        PlayerPickItemEvent event = pick(20, 8);
        listener.onPickItem(event);
        verify(event).setTargetSlot(4);
    }

    @Test
    void pickBlockIsCancelledWhenEverySlotIsLocked() {
        for (int i = 0; i < 9; i++) {
            when(inventory.getItem(i)).thenReturn(star);
        }
        PlayerPickItemEvent event = pick(20, 8);
        listener.onPickItem(event);
        verify(event).setCancelled(true);
    }

    @Test
    void pickBlockOntoAnOrdinarySlotIsLeftAlone() {
        fillHotbar();
        when(inventory.getItem(8)).thenReturn(star);
        PlayerPickItemEvent event = pick(20, 3);
        listener.onPickItem(event);
        verify(event, never()).setTargetSlot(anyInt());
        verify(event, never()).setCancelled(true);
    }

    @Test
    void pickingTheLockedItemItselfIsCancelled() {
        when(inventory.getItem(20)).thenReturn(star);
        PlayerPickItemEvent event = pick(20, 3);
        listener.onPickItem(event);
        verify(event).setCancelled(true);
    }

    // J3: animals, piglins and cows take the held item; villagers, players and boats must keep working
    @Test
    void animalsAndPiglinsCannotTakeTheItem() {
        for (Class<? extends Entity> type : List.of(Cow.class, Piglin.class, Horse.class)) {
            PlayerInteractEntityEvent event = interactEntity(mock(type));
            listener.onInteractEntity(event);
            verify(event).setCancelled(true);
        }
    }

    @Test
    void villagersPlayersNpcsAndBoatsStayUsable() {
        Entity npc = mock(Cow.class);
        when(npc.hasMetadata("NPC")).thenReturn(true);
        for (Entity target : List.of(mock(Villager.class), mock(Player.class), mock(Boat.class), npc)) {
            PlayerInteractEntityEvent event = interactEntity(target);
            listener.onInteractEntity(event);
            verify(event, never()).setCancelled(true);
        }
    }

    @Test
    void aPinnedArrowIsNotFired() {
        PlayerReadyArrowEvent ready = mock(PlayerReadyArrowEvent.class);
        when(ready.getArrow()).thenReturn(star);
        listener.onReadyArrow(ready);
        verify(ready).setCancelled(true);

        EntityShootBowEvent shot = mock(EntityShootBowEvent.class);
        when(shot.getEntity()).thenReturn(player);
        when(shot.getConsumable()).thenReturn(star);
        listener.onShootBow(shot);
        verify(shot).setCancelled(true);
    }

    // J6: with an empty main hand the click falls through to the off-hand copy
    @Test
    void theOffHandCopyCannotGoIntoALecternOrComposter() {
        for (Material type : List.of(Material.LECTERN, Material.COMPOSTER, Material.WATER_CAULDRON,
                Material.RESPAWN_ANCHOR, Material.CAKE)) {
            Block block = mock(Block.class);
            when(block.getType()).thenReturn(type);
            PlayerInteractEvent event = mock(PlayerInteractEvent.class);
            when(event.getPlayer()).thenReturn(player);
            when(event.getHand()).thenReturn(EquipmentSlot.OFF_HAND);
            when(event.getItem()).thenReturn(star);
            when(event.getAction()).thenReturn(Action.RIGHT_CLICK_BLOCK);
            when(event.getClickedBlock()).thenReturn(block);
            listener.onInteract(event);
            verify(event).setUseItemInHand(Event.Result.DENY);
            verify(event).setUseInteractedBlock(Event.Result.DENY);
        }
    }

    // J4: one item per slot instead of none at all
    @Test
    void theLaterItemWinsASharedSlot() {
        HotbarItem menu = item("menu", 8, 0);
        HotbarItem vip = item("vip-menu", 8, 0);
        HotbarItem other = item("warps", 0, 0);
        Map<Integer, HotbarItem> winners = ItemService.winnersBySlot(List.of(menu, vip, other));
        assertSame(vip, winners.get(8));
        assertSame(other, winners.get(0));
        assertEquals(2, winners.size());
    }

    @Test
    void priorityBeatsOrder() {
        HotbarItem vip = item("vip-menu", 8, 5);
        HotbarItem menu = item("menu", 8, 0);
        assertSame(vip, ItemService.winnersBySlot(List.of(vip, menu)).get(8));
    }

    private HotbarItem item(String id, int slot, int priority) {
        HotbarItem item = mock(HotbarItem.class, id);
        when(item.id()).thenReturn(id);
        when(item.slot()).thenReturn(slot);
        when(item.priority()).thenReturn(priority);
        return item;
    }

    private void fillHotbar() {
        for (int i = 0; i < 9; i++) {
            ItemStack cobble = stack(Material.COBBLESTONE);
            when(inventory.getItem(i)).thenReturn(cobble);
        }
    }

    private PlayerPickItemEvent pick(int source, int target) {
        PlayerPickItemEvent event = mock(PlayerPickItemEvent.class);
        when(event.getPlayer()).thenReturn(player);
        when(event.getSourceSlot()).thenReturn(source);
        when(event.getTargetSlot()).thenReturn(target);
        return event;
    }

    private PlayerInteractEntityEvent interactEntity(Entity target) {
        PlayerInteractEntityEvent event = mock(PlayerInteractEntityEvent.class);
        when(event.getRightClicked()).thenReturn(target);
        when(event.getPlayer()).thenReturn(player);
        when(event.getHand()).thenReturn(EquipmentSlot.HAND);
        when(inventory.getItem(EquipmentSlot.HAND)).thenReturn(star);
        return event;
    }

    private static ItemStack stack(Material type) {
        return mock(ItemStack.class, type.name());
    }
}
