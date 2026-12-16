package net.tfminecraft.recycler.manager;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import net.tfminecraft.recycler.GuiCache;
import net.tfminecraft.recycler.Recycler;
import net.tfminecraft.recycler.gui.RecyclerGuiHolder;
import net.tfminecraft.recycler.model.RecycleOutput;
import net.tfminecraft.recycler.model.RecycleSession;
import net.tfminecraft.recycler.provider.RecycleProviderChain;
import net.tfminecraft.recycler.provider.RecycleResult;
import net.tfminecraft.recycler.util.GridLayout;
import net.tfminecraft.recycler.util.ItemRef;
import net.tfminecraft.recycler.util.StationEffects;
import net.tfminecraft.tlibs.feedback.Arg;
import net.tfminecraft.tlibs.feedback.MessageType;
import net.kyori.adventure.text.Component;

/**
 * Builds and updates the station GUI.
 */
public final class InventoryManager {

    private final RecycleProviderChain providerChain;

    public InventoryManager(RecycleProviderChain providerChain) {
        this.providerChain = providerChain;
    }

    public void openMain(Player player, RecycleSession session) {
        RecyclerGuiHolder holder = new RecyclerGuiHolder(session.getToken());
        var inv = Recycler.plugin.getServer().createInventory(holder, GridLayout.SIZE,
                Recycler.plugin.getMessages().get("menu.title", MessageType.INFO).onLightBackground().component());
        holder.setInventory(inv);
        fillShell(inv);
        player.openInventory(inv);
        StationEffects.playOpen(player);
    }

    public void refreshPreview(Player player, RecycleSession session, EscrowManager escrow) {
        if (player.getOpenInventory().getTopInventory().getHolder() instanceof RecyclerGuiHolder holder
                && java.util.Objects.equals(holder.getToken(), session.getToken())) {
            var inv = holder.getInventory();
            clearPreview(inv);
            ItemStack escrowItem;
            try { escrowItem = escrow.getEscrow(session.getToken().owner()); }
            catch (java.io.IOException ex) { Recycler.plugin.getMessages().send(player, "storage.unreadable", MessageType.ERROR); return; }
            if (escrowItem != null) {
                inv.setItem(GridLayout.SLOT_INPUT, session.createDisplayCopy(escrowItem));
                RecycleResult result = providerChain.resolve(escrowItem);
                paintPreview(inv, result);
            } else {
                inv.setItem(GridLayout.SLOT_INPUT, null);
            }
        }
    }

    private void fillShell(org.bukkit.inventory.Inventory inv) {
        ItemStack filler = ItemRef.build(GuiCache.filler);
        if (filler == null) {
            filler = new ItemStack(Material.GRAY_STAINED_GLASS_PANE);
        }
        ItemRef.applyBlankDisplay(filler);
        ItemStack confirm = ItemRef.build(GuiCache.confirmButton);
        ItemStack arrow = ItemRef.build(GuiCache.arrowRight);
        if (arrow != null) {
            ItemRef.applyBlankDisplay(arrow);
        }

        for (int slot = 0; slot < GridLayout.SIZE; slot++) {
            if (GridLayout.isFillerSlot(slot)) {
                inv.setItem(slot, filler.clone());
            }
        }
        if (arrow != null) {
            for (int arrowSlot : GridLayout.ARROW_SLOTS) {
                inv.setItem(arrowSlot, arrow.clone());
            }
        }
        if (confirm != null) {
            confirm.editMeta(meta -> meta.displayName(Recycler.plugin.getMessages().button("confirm").item()));
            inv.setItem(GridLayout.SLOT_CONFIRM, confirm);
        }
    }

    private void clearPreview(org.bukkit.inventory.Inventory inv) {
        for (int slot : GridLayout.previewSlots()) {
            inv.setItem(slot, null);
        }
    }

    private void paintPreview(org.bukkit.inventory.Inventory inv, RecycleResult result) {
        if (!result.isHandled()) {
            return;
        }
        int index = 0;
        for (var output : result.getOutputs()) {
            if (index >= GridLayout.previewSlots().size()) {
                break;
            }
            var stack = ItemRef.build(output.itemPath());
            if (stack == null) {
                continue;
            }
            stack.setAmount(Math.min(64, output.baseAmount()));
            if (output.returnChance() >= 0) {
                addChanceLore(stack, output);
            }
            inv.setItem(GridLayout.previewSlots().get(index), stack);
            index++;
        }
    }

    /** Appends preview.scrap_chance from messages.yml under the item's own lore. */
    private static void addChanceLore(ItemStack stack, RecycleOutput output) {
        var added = Recycler.plugin.getMessages().get("preview.scrap_chance", MessageType.INFO,
                Arg.component("item", ItemRef.name(stack)),
                Arg.text("chance", formatChance(output.returnChance())),
                Arg.text("amount", output.baseAmount()));
        if (added.isEmpty()) {
            return;
        }
        var meta = stack.getItemMeta();
        List<Component> lore = meta.hasLore() ? new ArrayList<>(meta.lore()) : new ArrayList<>();
        lore.addAll(added.itemLines());
        meta.lore(lore);
        stack.setItemMeta(meta);
    }

    /** 0.5 -> "50%", 0.255 -> "25.5%". */
    private static String formatChance(double chance) {
        return new DecimalFormat("0.#", DecimalFormatSymbols.getInstance(Locale.ROOT)).format(chance * 100) + "%";
    }

}
