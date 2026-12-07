package com.yunexal.zomboid.combat;

import com.yunexal.zomboid.config.ZomboidConfig;
import com.yunexal.zomboid.reanimation.ReanimationManager;
import com.yunexal.zomboid.state.PlayerSurvivalState;
import com.yunexal.zomboid.state.StateManager;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerQuitEvent;

public class CombatTagManager implements Listener {

    private final ZomboidConfig cfg;
    private final StateManager stateManager;
    private final ReanimationManager reanimationManager;

    public CombatTagManager(ZomboidConfig cfg, StateManager stateManager, ReanimationManager reanimationManager) {
        this.cfg = cfg;
        this.stateManager = stateManager;
        this.reanimationManager = reanimationManager;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPvpDamage(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player victim)) return;

        Player attacker = null;
        if (event.getDamager() instanceof Player p) {
            attacker = p;
        } else if (event.getDamager() instanceof Projectile proj && proj.getShooter() instanceof Player p) {
            attacker = p;
        }

        if (attacker == null || attacker.getUniqueId().equals(victim.getUniqueId())) return;

        long until = System.currentTimeMillis() + cfg.combatTagSeconds * 1000L;
        stateManager.get(victim).combatTagUntil = Math.max(stateManager.get(victim).combatTagUntil, until);
        stateManager.get(attacker).combatTagUntil = Math.max(stateManager.get(attacker).combatTagUntil, until);
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onCombatQuit(PlayerQuitEvent event) {
        if (!cfg.killOnCombatLog) return;
        Player player = event.getPlayer();
        if (player.hasPermission("zomboid.admin") || player.isDead()) return;

        PlayerSurvivalState st = stateManager.getIfLoaded(player.getUniqueId());
        if (st != null && st.isInDangerOrCombat()) {
            reanimationManager.reanimateCombatLogger(player);
        }
    }
}
