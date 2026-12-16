package net.tfminecraft.recycler.util;

import java.util.Collections;
import java.util.Locale;

import org.bukkit.Material;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import net.kyori.adventure.text.Component;
import net.tfminecraft.tlibs.TLibs;

/**
 * Yaml refs use vanilla.MATERIAL, m.TYPE.ID, or ia.namespace:id.
 * TLibs paths use v.MATERIAL for vanilla items.
 */
public final class ItemRef {

    private ItemRef() {}

    public static String normalize(String ref) {
        if (ref == null || ref.isBlank()) {
            return "";
        }
        String trimmed = ref.trim();
        if (trimmed.toLowerCase().startsWith("vanilla.")) {
            return "v." + trimmed.substring("vanilla.".length()).toLowerCase();
        }
        return trimmed;
    }

    public static ItemStack build(String ref) {
        String normalized = normalize(ref);
        if (normalized.isBlank()) {
            return null;
        }
        try {
            ItemStack item = TLibs.getItemAPI().getCreator().getItemFromPath(normalized);
            if (item == null || item.getType() == Material.AIR) {
                return null;
            }
            return item.clone();
        } catch (Exception ex) {
            return null;
        }
    }

    /** The item's own name with its colours, or the material name of a plain vanilla item. */
    public static Component name(ItemStack item) {
        ItemMeta meta = item.getItemMeta();
        if (meta != null && meta.hasDisplayName()) {
            return meta.displayName();
        }
        if (meta != null && meta.hasItemName()) {
            return meta.itemName();
        }
        StringBuilder name = new StringBuilder();
        for (String word : item.getType().name().split("_")) {
            name.append(name.isEmpty() ? "" : " ").append(word.charAt(0)).append(word.substring(1).toLowerCase(Locale.ROOT));
        }
        return Component.text(name.toString());
    }

    /** Gray glass and other GUI fillers: no visible name or lore. */
    // Preserve the existing additional-tooltip component selection and legacy item text; hiding the whole tooltip is different.
    @SuppressWarnings({"deprecation"})
    public static void applyBlankDisplay(ItemStack item) {
        if (item == null) {
            return;
        }
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return;
        }
        meta.setDisplayName("");
        meta.setLore(Collections.emptyList());
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ADDITIONAL_TOOLTIP, ItemFlag.HIDE_ENCHANTS);
        item.setItemMeta(meta);
    }
}
