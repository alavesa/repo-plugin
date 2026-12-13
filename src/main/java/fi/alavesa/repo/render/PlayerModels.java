package fi.alavesa.repo.render;

import fi.alavesa.repo.RepoPlugin;
import fi.alavesa.repo.bbmodel.BbModel;
import fi.alavesa.repo.bbmodel.ModelRules;
import fi.alavesa.repo.bbmodel.Pose;
import fi.alavesa.repo.config.Settings;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Replaces every player's body with the model: the vanilla body is made invisible and a {@link ModelRig} follows the
 * player, animated by a {@link PlayerAnimator}. Spectators, dead players and players with the invisibility effect have
 * no model. While the model is not loaded (see the console) players keep their own bodies.
 * <p>
 * Server thread only.
 */
public final class PlayerModels {

    private static final double TELEPORT_BLOCKS = 8;

    private static final class Entry {
        ModelRig rig;
        PlayerAnimator animator;
        BodyYaw body;
        World world;
        Location last;
        double speed;
        boolean walking;
    }

    private final RepoPlugin plugin;
    private final Map<UUID, Entry> entries = new HashMap<>();
    private BukkitTask task;

    public PlayerModels(RepoPlugin plugin) { this.plugin = plugin; }

    /** Starts (or restarts, after a reload changed render.update-interval-ticks) the ticking task. */
    public void start() {
        if (task != null) task.cancel();
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, plugin.settings().updateInterval);
    }

    /** Removes every model and gives the players their own bodies back. */
    public void stop() {
        if (task != null) task.cancel();
        task = null;
        releaseAll();
    }

    /** Every model is rebuilt from the current model file and settings on the next tick. */
    public void refreshAll() { releaseAll(); }

    private void releaseAll() {
        for (UUID id : new ArrayList<>(entries.keySet())) release(id);
    }

    /** Plays the player's interact animation. */
    public void interact(Player player) {
        Entry e = entries.get(player.getUniqueId());
        if (e != null) e.animator.interact();
    }

    /** Removes the player's model and gives them their own body back. */
    public void release(UUID id) {
        Entry e = entries.remove(id);
        if (e == null) return;
        e.rig.remove();
        Player p = Bukkit.getPlayer(id);
        if (p != null) p.setInvisible(false);
    }

    public int count() { return entries.size(); }

    // ------------------------------------------------------------------ ticking

    private void tick() {
        BbModel model = plugin.model();
        if (model == null) return;
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (wants(p)) update(p, model);
            else release(p.getUniqueId());
        }
    }

    private static boolean wants(Player p) {
        return p.isOnline() && !p.isDead() && p.getGameMode() != GameMode.SPECTATOR && !p.hasPotionEffect(PotionEffectType.INVISIBILITY);
    }

    private void update(Player p, BbModel model) {
        Settings s = plugin.settings();
        Entry e = entries.get(p.getUniqueId());
        Location feet = p.getLocation();
        if (e != null && (!e.rig.intact() || e.world != feet.getWorld())) {
            release(p.getUniqueId());
            e = null;
        }
        if (e == null) {
            e = new Entry();
            e.rig = new ModelRig(plugin, model, s);
            e.rig.spawn(feet, p);
            e.animator = new PlayerAnimator(model, s.crossfadeTicks, s.overlayFadeTicks);
            e.body = new BodyYaw(s.maxHeadTurn, s.bodyTurnRate);
            e.world = feet.getWorld();
            entries.put(p.getUniqueId(), e);
            p.setInvisible(true);
        }

        double dt = s.updateInterval * 0.05;
        e.speed = smooth(e.speed, horizontalSpeed(e.last, feet, dt));
        e.last = feet;
        // a little hysteresis, so a player who just starts or stops does not flicker between the clips
        e.walking = !p.isInsideVehicle() && e.speed > (e.walking ? s.walkThreshold * 0.6 : s.walkThreshold);
        e.animator.setWalking(e.walking, clamp(e.speed / s.walkReferenceSpeed, 0.3, 2.5));
        e.animator.setSpeaking(plugin.speech().speaking(p.getUniqueId()));
        e.animator.advance(dt);

        double bodyYaw = e.body.update(feet.getYaw(), e.walking);
        Pose[] poses = e.animator.pose();
        var head = model.bone(ModelRules.HEAD_BONE);
        if (head != null) HeadLook.apply(poses[head.index], feet.getPitch(), e.body.headTurn(feet.getYaw()));
        e.rig.update(feet, (float) bodyYaw, poses);
    }

    /** Blocks per second moved on the ground plane since {@code from}; 0 after a teleport. */
    static double horizontalSpeed(Location from, Location to, double dt) {
        if (from == null || from.getWorld() != to.getWorld()) return 0;
        double dx = to.getX() - from.getX(), dz = to.getZ() - from.getZ();
        double d = Math.sqrt(dx * dx + dz * dz);
        return d > TELEPORT_BLOCKS ? 0 : d / dt;
    }

    private static double smooth(double previous, double now) { return previous * 0.5 + now * 0.5; }

    private static double clamp(double v, double lo, double hi) { return Math.max(lo, Math.min(hi, v)); }
}
