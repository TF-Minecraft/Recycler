package net.tfminecraft.recycler.command;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.TreeSet;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

import net.tfminecraft.recycler.Recycler;
import net.tfminecraft.recycler.manager.EscrowManager;
import net.tfminecraft.tlibs.feedback.Arg;
import net.tfminecraft.tlibs.feedback.MessageType;
import net.tfminecraft.tlibs.feedback.PluginMessages;
import net.tfminecraft.tlibs.feedback.SharedText;

public final class CommandManager implements CommandExecutor, TabCompleter, Listener {

    private static final List<String> ROOT_SUBCOMMANDS = List.of("reload", "escrow");
    private static final List<String> ESCROW_SUBCOMMANDS = List.of("list", "return");

    private Map<UUID, String> pendingOwnerNames = new HashMap<>();
    private Set<UUID> pendingOwners = Set.of();

    public void trackPendingOwners() {
        Recycler.plugin.getEscrowManager().store().onPendingOwnersChanged(this::refreshPendingOwnerNames);
    }

    private void refreshPendingOwnerNames(List<UUID> owners) {
        // Keep joined names while their owners remain pending; resolve only uncached profiles.
        Map<UUID, String> names = new HashMap<>();
        for (UUID owner : owners) {
            String cached = pendingOwnerNames.get(owner);
            if (cached != null) { names.put(owner, cached); continue; }
            try {
                String name = Bukkit.getOfflinePlayer(owner).getName();
                if (name != null) names.put(owner, name);
            } catch (RuntimeException ex) {
                Recycler.plugin.getLogger().warning("Recycler pending owner name unavailable: " + owner + " " + ex.getMessage());
            }
        }
        pendingOwners = Set.copyOf(owners);
        pendingOwnerNames = names;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (pendingOwners.contains(player.getUniqueId())) {
            pendingOwnerNames.put(player.getUniqueId(), player.getName());
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        PluginMessages messages = Recycler.plugin.getMessages();
        if (!sender.hasPermission("recycler.admin")) {
            messages.shared(SharedText.NO_PERMISSION).send(sender);
            return true;
        }
        if (args.length == 0) {
            messages.send(sender, "command.usage", MessageType.USAGE);
            return true;
        }
        if ("reload".equalsIgnoreCase(args[0])) {
            boolean ok = Recycler.plugin.reloadAll();
            messages.send(sender, ok ? "reload.success" : "reload.failed", MessageType.STAFF);
            return true;
        }
        if ("escrow".equalsIgnoreCase(args[0])) {
            return handleEscrow(sender, args);
        }
        messages.send(sender, "command.unknown", MessageType.STAFF);
        return true;
    }

    private boolean handleEscrow(CommandSender sender, String[] args) {
        PluginMessages messages = Recycler.plugin.getMessages();
        EscrowManager escrow = Recycler.plugin.getEscrowManager();
        if (args.length < 2) {
            messages.send(sender, "command.escrow_usage", MessageType.USAGE);
            return true;
        }
        if ("list".equalsIgnoreCase(args[1])) {
            messages.send(sender, "command.queues", MessageType.STAFF);
            for (String row : escrow.describeQueues()) {
                messages.send(sender, "command.queue", MessageType.LIST, Arg.text("queue", row));
            }
            return true;
        }
        if ("return".equalsIgnoreCase(args[1])) {
            if (args.length < 3) {
                messages.send(sender, "command.return_usage", MessageType.USAGE);
                return true;
            }
            String targetName = args[2];
            Player online = Bukkit.getPlayer(targetName);
            if (online != null) {
                boolean hadEscrow = escrow.hasEscrow(online.getUniqueId());
                boolean hadPending = escrow.hasPending(online.getUniqueId());
                escrow.adminReturn(online);
                messages.send(sender, hadEscrow || hadPending ? "command.return_requested" : "command.return_nothing",
                        MessageType.STAFF, Arg.text("player", online.getName()));
                return true;
            }
            for (UUID id : escrow.listPendingPlayerIds()) {
                OfflinePlayer offline = Bukkit.getOfflinePlayer(id);
                if (offline.getName() != null && offline.getName().equalsIgnoreCase(targetName)) {
                    messages.send(sender, "command.return_offline", MessageType.STAFF, Arg.text("player", offline.getName()));
                    return true;
                }
            }
            messages.send(sender, "command.return_unknown", MessageType.STAFF, Arg.text("player", targetName));
            return true;
        }
        messages.send(sender, "command.escrow_unknown", MessageType.STAFF);
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.hasPermission("recycler.admin")) {
            return Collections.emptyList();
        }
        if (args.length == 1) {
            return filterPrefix(ROOT_SUBCOMMANDS, args[0]);
        }
        if (args.length == 2 && "escrow".equalsIgnoreCase(args[0])) {
            return filterPrefix(ESCROW_SUBCOMMANDS, args[1]);
        }
        if (args.length == 3 && "escrow".equalsIgnoreCase(args[0]) && "return".equalsIgnoreCase(args[1])) {
            TreeSet<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
            names.addAll(pendingOwnerNames.values());
            for (Player player : Bukkit.getOnlinePlayers()) {
                names.add(player.getName());
            }
            return filterPrefix(new ArrayList<>(names), args[2]);
        }
        return Collections.emptyList();
    }

    private static List<String> filterPrefix(List<String> options, String prefix) {
        if (prefix == null || prefix.isEmpty()) {
            return options;
        }
        String lower = prefix.toLowerCase(Locale.ROOT);
        List<String> matches = new ArrayList<>();
        for (String option : options) {
            if (option.toLowerCase(Locale.ROOT).startsWith(lower)) {
                matches.add(option);
            }
        }
        return matches;
    }
}
