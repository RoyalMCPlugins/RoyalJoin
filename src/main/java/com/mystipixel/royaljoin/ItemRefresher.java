package com.mystipixel.royaljoin;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/**
 * Runs once a second. Notices a player who gained or lost an item (a rank bought, room made in a full
 * inventory) and rewrites items with {@code refresh-seconds} so their placeholders stay current.
 */
final class ItemRefresher implements Runnable {

    private final RoyalJoinPlugin plugin;
    private final ItemService items;
    private long seconds;

    ItemRefresher(RoyalJoinPlugin plugin, ItemService items) {
        this.plugin = plugin;
        this.items = items;
    }

    @Override
    public void run() {
        seconds++;
        int check = plugin.permissionCheckSeconds();
        boolean checkNow = check > 0 && seconds % check == 0;
        plugin.cooldowns().dropExpired();
        if (!checkNow && !plugin.hasRefreshingItems()) {
            return;
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.isDead()) {
                continue;                        // the respawn hands the items out
            }
            if (checkNow) {
                items.applyIfChanged(player);
            }
            items.refreshText(player, seconds);
        }
    }
}
