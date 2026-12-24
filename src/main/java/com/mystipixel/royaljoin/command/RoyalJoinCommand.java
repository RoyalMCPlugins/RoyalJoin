package com.mystipixel.royaljoin.command;

import com.mystipixel.royaljoin.RoyalJoinPlugin;
import com.mystipixel.royaljoin.message.MessageManager;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;

/** {@code /royaljoin reload | refresh [player|all] | toggle}. */
public final class RoyalJoinCommand implements CommandExecutor, TabCompleter {

    private static final String ADMIN = "royaljoin.admin";
    private static final String TOGGLE = "royaljoin.toggle";

    private final RoyalJoinPlugin plugin;
    private final MessageManager messages;

    public RoyalJoinCommand(RoyalJoinPlugin plugin, MessageManager messages) {
        this.plugin = plugin;
        this.messages = messages;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command,
                             @NotNull String label, String[] args) {
        switch (args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT)) {
            case "reload" -> {
                if (allowed(sender, ADMIN)) {
                    reload(sender);
                }
            }
            case "refresh" -> {
                if (allowed(sender, ADMIN)) {
                    refresh(sender, args.length > 1 ? args[1] : "all");
                }
            }
            case "toggle" -> {
                if (allowed(sender, TOGGLE)) {
                    toggle(sender);
                }
            }
            default -> messages.send(sender, "usage", "label", label);
        }
        return true;
    }

    private boolean allowed(CommandSender sender, String permission) {
        if (sender.hasPermission(permission)) {
            return true;
        }
        messages.send(sender, "no-permission");
        return false;
    }

    private void reload(CommandSender sender) {
        messages.reload();
        RoyalJoinPlugin.ReloadResult result = plugin.reloadItems();
        if (!result.success()) {
            messages.send(sender, "reload-failed", "error", result.error());
            return;
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            plugin.itemService().apply(player);
        }
        messages.send(sender, "reloaded", "items", String.valueOf(plugin.itemCount()),
                "players", String.valueOf(Bukkit.getOnlinePlayers().size()));
    }

    private void refresh(CommandSender sender, String who) {
        Collection<? extends Player> targets;
        if (who.equalsIgnoreCase("all")) {
            targets = Bukkit.getOnlinePlayers();
        } else {
            Player target = Bukkit.getPlayerExact(who);
            if (target == null) {
                messages.send(sender, "player-not-found", "player", who);
                return;
            }
            targets = List.of(target);
        }
        int done = 0;
        for (Player player : targets) {
            if (plugin.itemService().apply(player)) {
                done++;
            }
        }
        messages.send(sender, "refreshed", "players", String.valueOf(done));
        if (done < targets.size()) {
            messages.send(sender, "refresh-no-room", "players", String.valueOf(targets.size() - done));
        }
    }

    private void toggle(CommandSender sender) {
        if (!plugin.allowToggle()) {
            messages.send(sender, "toggle-disabled");
        } else if (sender instanceof Player player) {
            if (plugin.itemService().toggle(player)) {
                messages.send(player, "toggled-off");
            } else {
                messages.send(player, "toggled-on");
            }
        } else {
            messages.send(sender, "players-only");
        }
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
                                      @NotNull String alias, String[] args) {
        boolean admin = sender.hasPermission(ADMIN);
        List<String> options = new ArrayList<>();
        if (args.length == 1) {
            if (admin) {
                options.addAll(List.of("reload", "refresh"));
            }
            if (plugin.allowToggle() && sender.hasPermission(TOGGLE)) {
                options.add("toggle");
            }
        } else if (args.length == 2 && admin && args[0].equalsIgnoreCase("refresh")) {
            options.add("all");
            Bukkit.getOnlinePlayers().forEach(player -> options.add(player.getName()));
        }
        String typed = args[args.length - 1].toLowerCase(Locale.ROOT);
        options.removeIf(option -> !option.toLowerCase(Locale.ROOT).startsWith(typed));
        return options;
    }
}
