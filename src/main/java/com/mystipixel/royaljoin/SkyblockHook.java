package com.mystipixel.royaljoin;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;

import java.util.function.Consumer;

/**
 * Listens for RoyalSkyblock's profile switch, which replaces the whole inventory and may not change the
 * player's world. By class name, so RoyalJoin neither needs nor builds against RoyalSkyblock.
 */
final class SkyblockHook {

    private static final String SWITCH_EVENT = "com.mystipixel.royalskyblock.api.ProfileSwitchEvent";

    private SkyblockHook() {
    }

    static void register(RoyalJoinPlugin plugin, Listener owner, Consumer<Player> onSwitch) {
        Plugin skyblock = Bukkit.getPluginManager().getPlugin("RoyalSkyblock");
        if (skyblock == null) {
            return;
        }
        try {
            Class<? extends Event> type = Class.forName(SWITCH_EVENT, false, skyblock.getClass().getClassLoader())
                    .asSubclass(Event.class);
            var getPlayer = type.getMethod("getPlayer");
            Bukkit.getPluginManager().registerEvent(type, owner, EventPriority.MONITOR, (listener, event) -> {
                if (!type.isInstance(event)) {
                    return;
                }
                try {
                    onSwitch.accept((Player) getPlayer.invoke(event));
                } catch (ReflectiveOperationException e) {
                    plugin.getLogger().warning("Could not read RoyalSkyblock's profile switch: " + e);
                }
            }, plugin);
        } catch (ReflectiveOperationException | LinkageError e) {
            plugin.getLogger().info("This RoyalSkyblock version has no profile switch event; items refresh on"
                    + " join, respawn and world change only.");
        }
    }
}
