package com.yunexal.zomboid.ui;

import com.yunexal.zomboid.items.RecipeManager;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;

public class CraftGuideGUI implements Listener {

    private static final class GuideHolder implements InventoryHolder {
        @Override
        public Inventory getInventory() {
            return null;
        }
    }

    private final RecipeManager recipeManager;

    public CraftGuideGUI(RecipeManager recipeManager) {
        this.recipeManager = recipeManager;
    }

    public void open(Player player) {
        List<RecipeManager.GuideEntry> entries = recipeManager.getGuideEntries();
        Inventory inv = Bukkit.createInventory(new GuideHolder(), 45,
                Component.text("Середньовічний Довідник Рецептів", NamedTextColor.DARK_GREEN));

        ItemStack border = new ItemStack(Material.GRAY_STAINED_GLASS_PANE);
        ItemMeta bMeta = border.getItemMeta();
        bMeta.displayName(Component.text(" "));
        border.setItemMeta(bMeta);
        for (int i = 0; i < 45; i++) {
            if (i < 9 || i >= 36 || i % 9 == 0 || i % 9 == 8) {
                inv.setItem(i, border);
            }
        }

        int[] contentSlots = {
                10, 11, 12, 13, 14, 15, 16,
                19, 20, 21, 22, 23, 24, 25,
                28, 29, 30, 31, 32, 33, 34
        };

        for (int i = 0; i < entries.size() && i < contentSlots.length; i++) {
            RecipeManager.GuideEntry e = entries.get(i);
            ItemStack icon = e.result().clone();
            ItemMeta meta = icon.getItemMeta();
            List<Component> lore = meta.lore() != null ? new ArrayList<>(meta.lore()) : new ArrayList<>();
            lore.add(Component.empty());
            lore.add(Component.text("Категорія: ", NamedTextColor.DARK_GRAY)
                    .append(Component.text(e.category(), NamedTextColor.AQUA)).decoration(TextDecoration.ITALIC, false));
            lore.add(Component.text("Спосіб: ", NamedTextColor.DARK_GRAY)
                    .append(Component.text(e.method(), NamedTextColor.GOLD)).decoration(TextDecoration.ITALIC, false));
            lore.add(Component.text("Інгредієнти:", NamedTextColor.YELLOW).decoration(TextDecoration.ITALIC, false));
            for (String ing : e.ingredients()) {
                lore.add(Component.text("  • " + ing, NamedTextColor.WHITE).decoration(TextDecoration.ITALIC, false));
            }
            meta.lore(lore);
            icon.setItemMeta(meta);
            inv.setItem(contentSlots[i], icon);
        }

        // Info book about boiling & barricades
        ItemStack tip = new ItemStack(Material.BOOK);
        ItemMeta tMeta = tip.getItemMeta();
        tMeta.displayName(Component.text("Правила виживання й барикад", NamedTextColor.GOLD).decoration(TextDecoration.ITALIC, false));
        tMeta.lore(List.of(
                Component.text("• Барикади: ПКМ дошками по дверях/склу (до 4 шарів)", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false),
                Component.text("• Демонтаж: Shift+ПКМ ломом або сокирою", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false),
                Component.text("• Кип'ятіння: ПКМ сирою водою по запаленому вогнищу/казану", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false),
                Component.text("• Очищення бинтів: ПКМ по киплячому казану з водою", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false),
                Component.text("• Голос / Чат: !текст — крик, /w — шепіт, Shift — стелс", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false)
        ));
        tip.setItemMeta(tMeta);
        inv.setItem(40, tip);

        player.openInventory(inv);
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (event.getInventory().getHolder() instanceof GuideHolder) {
            event.setCancelled(true);
        }
    }
}
