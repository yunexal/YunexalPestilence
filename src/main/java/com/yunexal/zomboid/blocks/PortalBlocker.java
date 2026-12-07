package com.yunexal.zomboid.blocks;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.world.PortalCreateEvent;

public class PortalBlocker implements Listener {

    @EventHandler
    public void onPortalCreate(PortalCreateEvent event) {
        event.setCancelled(true);
        if (event.getEntity() instanceof Player player) {
            player.sendMessage(Component.text("Брама запечатана орденом. Створення порталів за межі карантину заборонено!", NamedTextColor.RED));
        }
    }

    @EventHandler
    public void onPlayerPortal(PlayerPortalEvent event) {
        event.setCancelled(true);
        event.getPlayer().sendMessage(Component.text("Магічні брами зруйновано. Вихід із зачумлених земель неможливий.", NamedTextColor.DARK_RED));
    }
}
