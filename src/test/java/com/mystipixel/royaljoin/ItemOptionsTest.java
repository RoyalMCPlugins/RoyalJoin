package com.mystipixel.royaljoin;

import com.mystipixel.royaljoin.HotbarItem.Trigger;
import com.mystipixel.royaljoin.message.MessageManager;
import com.mystipixel.royaljoin.util.HeadTexture;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ItemOptionsTest {

    @TempDir Path data;

    private RoyalJoinPlugin plugin;
    private JoinListener listener;
    private Player player;
    private HotbarItem item;
    private ItemStack star;

    @BeforeEach
    void setUp() {
        plugin = mock(RoyalJoinPlugin.class);
        ItemService items = mock(ItemService.class);
        listener = new JoinListener(plugin, items);
        when(plugin.cooldowns()).thenReturn(new CooldownTracker());
        when(plugin.messages()).thenReturn(mock(MessageManager.class));
        World world = mock(World.class);
        player = mock(Player.class);
        when(player.getWorld()).thenReturn(world);
        when(player.getName()).thenReturn("Alex");
        when(player.getUniqueId()).thenReturn(new UUID(0, 1));
        when(player.isOnline()).thenReturn(true);
        when(player.performCommand(anyString())).thenReturn(true);
        item = mock(HotbarItem.class);
        when(item.locked()).thenReturn(true);
        when(item.appliesTo(player)).thenReturn(true);
        when(item.actions(any())).thenReturn(List.of());
        when(plugin.item(world, "menu")).thenReturn(item);
        star = mock(ItemStack.class);
        when(items.idOf(star)).thenReturn("menu");
        when(items.isOurs(star)).thenReturn(true);
    }

    // --- actions

    @Test
    void theShortFormStillMeansOneCommandOnOneClick() throws Exception {
        Map<Trigger, List<ItemAction>> right = actions("command: menu");
        assertEquals(Map.of(Trigger.RIGHT, List.of(ItemAction.command("menu", false))), right);
        Map<Trigger, List<ItemAction>> either = actions("command: menu\nclick: either\nas-console: true");
        assertEquals(List.of(ItemAction.command("menu", true)), either.get(Trigger.LEFT));
        assertEquals(List.of(ItemAction.command("menu", true)), either.get(Trigger.RIGHT));
    }

    @Test
    void clicksAddToTheShortFormAndWinWhereBothAreSet() throws Exception {
        Map<Trigger, List<ItemAction>> actions = actions("""
                command: menu
                clicks:
                  left: ["[message] &aHi", "[console] /give %player% bread", "profile"]
                  shift-right: warps
                """);
        assertEquals(List.of(ItemAction.command("menu", false)), actions.get(Trigger.RIGHT));
        assertEquals(List.of(new ItemAction(ItemAction.Type.MESSAGE, "&aHi", null),
                ItemAction.command("give %player% bread", true),
                ItemAction.command("profile", false)), actions.get(Trigger.LEFT));
        assertEquals(List.of(ItemAction.command("warps", false)), actions.get(Trigger.SHIFT_RIGHT));
        assertEquals(java.util.Set.of(Trigger.LEFT), actions("command: ''\nclicks:\n  left: spawn").keySet());
        assertEquals("spawn", actions("command: menu\nclicks:\n  right: spawn").get(Trigger.RIGHT).get(0).text());
    }

    @Test
    void brokenActionsAreRejected() {
        for (String yaml : List.of("name: x", "clicks: 5", "clicks:\n  middle: menu", "clicks:\n  left: []",
                "clicks:\n  left: ['[consol] x']", "clicks:\n  left: ['[sound] a.b loud']",
                "clicks:\n  left: ['[player]']")) {
            assertThrows(ConfigException.class, () -> actions(yaml), yaml);
        }
    }

    @Test
    void aSoundTakesVolumeAndPitch() throws Exception {
        var sound = actions("clicks:\n  left: '[sound] ui.button.click 0.5 2'").get(Trigger.LEFT).get(0).sound();
        assertEquals("minecraft:ui.button.click", sound.name().asString());
        assertEquals(0.5f, sound.volume());
        assertEquals(2f, sound.pitch());
    }

    @Test
    void aShiftClickRunsItsOwnActionsInOrder() {
        try (var bukkit = noPlaceholders()) {
            when(player.isSneaking()).thenReturn(true);
            when(item.actions(Trigger.SHIFT_RIGHT)).thenReturn(List.of(
                    ItemAction.command("first %player%", false), ItemAction.command("second", false)));
            listener.onInteract(click(Action.RIGHT_CLICK_AIR, null));
            var order = inOrder(player);
            order.verify(player).performCommand("first Alex");
            order.verify(player).performCommand("second");
        }
    }

    @Test
    void theItemsOwnCooldownBlocksTheSecondUse() {
        CooldownTracker cooldowns = new CooldownTracker();
        cooldowns.configure(0, 0, 1000, 0);
        when(plugin.cooldowns()).thenReturn(cooldowns);
        when(item.cooldownSeconds()).thenReturn(30);
        when(item.actions(Trigger.RIGHT)).thenReturn(List.of(ItemAction.command("menu", false)));
        try (var bukkit = noPlaceholders()) {
            listener.onInteract(click(Action.RIGHT_CLICK_AIR, null));
            listener.onInteract(click(Action.RIGHT_CLICK_AIR, null));
        }
        verify(player, times(1)).performCommand("menu");
        verify(plugin.messages()).send(player, "item-cooldown", "seconds", "30");
    }

    @Test
    void anItemCooldownExpiresAndIsPerItem() {
        CooldownTracker cooldowns = new CooldownTracker();
        UUID id = new UUID(0, 1);
        assertEquals(0, cooldowns.checkItem(id, "a", 10, 1000));
        assertEquals(9, cooldowns.checkItem(id, "a", 10, 2500));
        assertEquals(0, cooldowns.checkItem(id, "b", 10, 2500));
        cooldowns.dropExpired(5000);
        assertEquals(6, cooldowns.checkItem(id, "a", 10, 5000));
        assertEquals(0, cooldowns.checkItem(id, "a", 10, 11000));
    }

    @Test
    void droppingTheItemDoesNotRunItsLeftClick() {
        when(item.actions(Trigger.LEFT)).thenReturn(List.of(ItemAction.command("menu", false)));
        Item entity = mock(Item.class);
        when(entity.getItemStack()).thenReturn(star);
        PlayerDropItemEvent drop = mock(PlayerDropItemEvent.class);
        when(drop.getPlayer()).thenReturn(player);
        when(drop.getItemDrop()).thenReturn(entity);
        listener.onDrop(drop);
        listener.onInteract(click(Action.LEFT_CLICK_AIR, null));
        verify(player, never()).performCommand(anyString());
    }

    // --- open-blocks

    @Test
    void openBlocksLetsAChestOpenButNotForASneakingPlayer() {
        when(item.openBlocks()).thenReturn(true);
        when(item.actions(any())).thenReturn(List.of(ItemAction.command("menu", false)));
        PlayerInteractEvent open = click(Action.RIGHT_CLICK_BLOCK, Material.CHEST);
        listener.onInteract(open);
        verify(open, never()).setCancelled(true);
        verify(open).setUseItemInHand(Event.Result.DENY);
        PlayerInteractEvent swing = click(Action.LEFT_CLICK_BLOCK, Material.CHEST);
        listener.onInteract(swing);
        verify(swing).setCancelled(true);
        verify(player, never()).performCommand(anyString());

        when(player.isSneaking()).thenReturn(true);
        try (var bukkit = noPlaceholders()) {
            PlayerInteractEvent sneak = click(Action.RIGHT_CLICK_BLOCK, Material.CHEST);
            listener.onInteract(sneak);
            verify(sneak).setCancelled(true);
        }
        verify(player).performCommand("menu");
    }

    @Test
    void onlyBlocksARightClickUsesCountAsOpenable() {
        for (Material type : List.of(Material.ENDER_CHEST, Material.OAK_DOOR, Material.RED_SHULKER_BOX,
                Material.STONE_BUTTON, Material.CHIPPED_ANVIL, Material.OAK_FENCE_GATE)) {
            assertTrue(JoinListener.isOpenable(type), type.name());
        }
        for (Material type : List.of(Material.STONE, Material.IRON_DOOR, Material.OAK_FENCE, Material.LECTERN)) {
            assertFalse(JoinListener.isOpenable(type), type.name());
        }
    }

    @Test
    void aCopyNeverLandsOnTheGround() {
        Item entity = mock(Item.class);
        when(entity.getItemStack()).thenReturn(star);
        ItemSpawnEvent spawn = mock(ItemSpawnEvent.class);
        when(spawn.getEntity()).thenReturn(entity);
        listener.onItemSpawn(spawn);
        verify(spawn).setCancelled(true);
    }

    // --- worlds

    @Test
    void aStarInAWorldNameStandsForAnyText() {
        assertTrue(WorldPattern.of("island_*").matches("Island_12ab"));
        assertTrue(WorldPattern.of("*_nether").matches("farm_nether"));
        assertFalse(WorldPattern.of("island_*").matches("my_island_1"));
        assertTrue(WorldPattern.of("a.b").matches("a.b"));
        assertFalse(WorldPattern.of("a.b").matches("axb"));
    }

    @Test
    void aWorldFileCanNameItsWorlds() throws Exception {
        write("config.yml", "items: {}\n");
        write("worlds/farm.yml", "items: {}\n");
        write("worlds/islands.yml", "worlds: ['island_*', 'f*']\nitems: {}\n");
        write("worlds/special.yml", "worlds: [island_vip]\nitems: {}\n");
        RoyalJoinPlugin.ActiveConfig config = RoyalJoinPlugin.loadCandidate(data.toFile());
        assertEquals("islands", config.fileFor("island_1"));
        assertEquals("special", config.fileFor("Island_VIP"));
        assertEquals("farm", config.fileFor("farm"));
        assertNull(config.fileFor("islands"), "the file name stops counting once worlds are listed");
        assertNull(config.fileFor("hub"));
    }

    @Test
    void aBrokenWorldFileStillKeepsItsWorldsEmpty() throws Exception {
        write("config.yml", "items: {}\n");
        write("worlds/islands.yml", "worlds: ['island_*']\ninherit-default: maybe\nitems: {}\n");
        RoyalJoinPlugin.ActiveConfig config = RoyalJoinPlugin.loadCandidate(data.toFile(), new ArrayList<>());
        assertEquals("islands", config.fileFor("island_1"));
        assertTrue(config.perWorld().get("islands").isEmpty());
        assertThrows(ConfigException.class, () -> RoyalJoinPlugin.loadCandidate(data.toFile()));
    }

    // --- heads

    @Test
    void aHeadTextureIsReadInAllThreeForms() {
        String hash = "3b60a1f6d562f52aaebbf1434f1de147933a3affe0e764fa49ea057536623cd3";
        String fromHash = HeadTexture.toBase64(hash);
        assertEquals(fromHash, HeadTexture.toBase64("https://textures.minecraft.net/texture/" + hash));
        assertEquals(fromHash, HeadTexture.toBase64(fromHash));
        assertTrue(new String(Base64.getDecoder().decode(fromHash), StandardCharsets.UTF_8).contains(hash));
        assertNull(HeadTexture.toBase64("not a texture"));
        assertNull(HeadTexture.toBase64(Base64.getEncoder().encodeToString("hello".getBytes())));
    }

    @Test
    void containersAreNeverMarkedToFollowThePlayer() {
        assertTrue(HotbarItem.holdsItems(Material.BUNDLE));
        assertTrue(HotbarItem.holdsItems(Material.RED_SHULKER_BOX));
        assertFalse(HotbarItem.holdsItems(Material.NETHER_STAR));
    }

    private static Map<Trigger, List<ItemAction>> actions(String yaml) throws Exception {
        YamlConfiguration section = new YamlConfiguration();
        section.loadFromString(yaml);
        return HotbarItem.readActions(section, "menu");
    }

    private static org.mockito.MockedStatic<org.bukkit.Bukkit> noPlaceholders() {
        var bukkit = mockStatic(org.bukkit.Bukkit.class);
        var plugins = mock(org.bukkit.plugin.PluginManager.class);
        bukkit.when(org.bukkit.Bukkit::getPluginManager).thenReturn(plugins);
        return bukkit;
    }

    private PlayerInteractEvent click(Action action, Material block) {
        PlayerInteractEvent event = mock(PlayerInteractEvent.class);
        when(event.getPlayer()).thenReturn(player);
        when(event.getHand()).thenReturn(EquipmentSlot.HAND);
        when(event.getItem()).thenReturn(star);
        when(event.getAction()).thenReturn(action);
        if (block != null) {
            Block clicked = mock(Block.class);
            when(clicked.getType()).thenReturn(block);
            when(event.getClickedBlock()).thenReturn(clicked);
        }
        return event;
    }

    private void write(String relative, String body) throws Exception {
        Path file = data.resolve(relative);
        Files.createDirectories(file.getParent());
        Files.writeString(file, body);
    }
}
