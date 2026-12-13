package fi.alavesa.repo.movement;

import fi.alavesa.repo.RepoPlugin;
import fi.alavesa.repo.config.Settings;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerToggleSprintEvent;
import org.bukkit.scheduler.BukkitTask;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Survival and adventure players can only walk. The client decides whether it sprints or jumps, so the server takes away
 * what the client asks for:
 * <ul>
 *   <li>jumping: a transient modifier of -100% on the jump strength attribute (a jump of 0 is no jump);</li>
 *   <li>sprinting: the client refuses to sprint with a food level of 6 or less, so the food level is held at 6.
 *       The player's real food level is kept and put back when they are free again (creative, walk-only off, leaving).</li>
 * </ul>
 * Without food, vanilla regeneration stops, so a restricted player heals 1 health every movement.regen-ticks instead.
 * Creative and spectator players are never restricted.
 */
public final class WalkOnly implements Listener {

    /** The client cannot sprint with this much food (it needs more than 6). */
    static final int LOCKED_FOOD = 6;
    private static final int PERIOD = 10;

    private record Saved(int food, float saturation, float exhaustion) { }

    private final RepoPlugin plugin;
    private final NamespacedKey jumpKey;
    private final Map<UUID, Saved> saved = new HashMap<>();
    private final Map<UUID, Integer> regenClock = new HashMap<>();
    private BukkitTask task;

    public WalkOnly(RepoPlugin plugin) {
        this.plugin = plugin;
        this.jumpKey = new NamespacedKey(plugin, "no_jump");
    }

    public void start() {
        if (task != null) task.cancel();
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, PERIOD);
    }

    /** Frees everybody (the server stops, or the plugin is reloaded). */
    public void stop() {
        if (task != null) task.cancel();
        task = null;
        for (Player p : Bukkit.getOnlinePlayers()) free(p);
    }

    /** True for a player this plugin currently holds back. */
    public boolean restricted(Player p) {
        GameMode m = p.getGameMode();
        return plugin.settings().walkOnly && (m == GameMode.SURVIVAL || m == GameMode.ADVENTURE);
    }

    private void tick() {
        Settings s = plugin.settings();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!restricted(p)) {
                free(p);
                continue;
            }
            hold(p);
            if (s.regenTicks > 0 && !p.isDead()) regen(p, s.regenTicks);
        }
    }

    private void hold(Player p) {
        if (!saved.containsKey(p.getUniqueId())) saved.put(p.getUniqueId(), new Saved(p.getFoodLevel(), p.getSaturation(), p.getExhaustion()));
        if (p.getFoodLevel() != LOCKED_FOOD) p.setFoodLevel(LOCKED_FOOD);
        if (p.isSprinting()) p.setSprinting(false);
        AttributeInstance jump = p.getAttribute(Attribute.JUMP_STRENGTH);
        if (jump != null && jump.getModifier(jumpKey) == null)
            jump.addTransientModifier(new AttributeModifier(jumpKey, -1.0, AttributeModifier.Operation.ADD_SCALAR));
    }

    private void free(Player p) {
        AttributeInstance jump = p.getAttribute(Attribute.JUMP_STRENGTH);
        if (jump != null && jump.getModifier(jumpKey) != null) jump.removeModifier(jumpKey);
        Saved before = saved.remove(p.getUniqueId());
        regenClock.remove(p.getUniqueId());
        if (before != null) {
            p.setFoodLevel(before.food());
            p.setSaturation(before.saturation());
            p.setExhaustion(before.exhaustion());
        }
    }

    private void regen(Player p, int every) {
        double max = p.getAttribute(Attribute.MAX_HEALTH).getValue();
        if (p.getHealth() >= max) {
            regenClock.remove(p.getUniqueId());
            return;
        }
        int clock = regenClock.merge(p.getUniqueId(), PERIOD, Integer::sum);
        if (clock < every) return;
        regenClock.put(p.getUniqueId(), 0);
        p.heal(1.0, EntityRegainHealthEvent.RegainReason.REGEN);
    }

    // ------------------------------------------------------------------ events

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onSprint(PlayerToggleSprintEvent event) {
        if (event.isSprinting() && restricted(event.getPlayer())) event.setCancelled(true);
    }

    /** Eating and hunger do nothing while the food level is held. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFood(FoodLevelChangeEvent event) {
        if (event.getEntity() instanceof Player p && saved.containsKey(p.getUniqueId()) && restricted(p)) event.setCancelled(true);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        Bukkit.getScheduler().runTask(plugin, () -> { if (p.isOnline() && restricted(p)) hold(p); });
    }

    /** Restores the real food level before the player's data is saved. */
    @EventHandler
    public void onQuit(PlayerQuitEvent event) { free(event.getPlayer()); }

    /** The respawn gives a full food bar: forget the old one. */
    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        saved.remove(event.getPlayer().getUniqueId());
        regenClock.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onGameMode(PlayerGameModeChangeEvent event) {
        Player p = event.getPlayer();
        // the mode changes after this event: look at the result on the next tick
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!p.isOnline()) return;
            if (restricted(p)) hold(p);
            else free(p);
        });
    }
}
