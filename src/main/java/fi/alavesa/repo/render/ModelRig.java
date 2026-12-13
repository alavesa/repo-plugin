package fi.alavesa.repo.render;

import fi.alavesa.repo.RepoPlugin;
import fi.alavesa.repo.bbmodel.BbModel;
import fi.alavesa.repo.bbmodel.BbModel.Bone;
import fi.alavesa.repo.bbmodel.Pose;
import fi.alavesa.repo.bbmodel.Skeleton;
import fi.alavesa.repo.config.Settings;
import fi.alavesa.repo.pack.ItemModelWriter;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.joml.Matrix4d;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;

/**
 * A player's model in the world: one {@code item_display} per bone (a second, full-bright one for the bone's emissive
 * faces), posed from {@link Pose}s. The displays are not persistent.
 * <p>
 * The displays are not passengers (a passenger is only ticked on the client while its vehicle is, and its position
 * depends on the player's pose). They are teleported to the player's feet whenever the player moved, with a teleport
 * duration equal to the smoothing time, and every bone's transformation is interpolated over the same time. The body
 * yaw and the model scale are part of the transformation; the displays themselves never rotate.
 * Only bones whose matrix changed since the last update are sent.
 * <p>
 * Server thread only.
 */
public final class ModelRig {

    private static final class Part {
        final Bone bone;
        final ItemDisplay display;
        final float[] last = new float[16];
        boolean sent;

        Part(Bone bone, ItemDisplay display) { this.bone = bone; this.display = display; }
    }

    private final RepoPlugin plugin;
    private final BbModel model;
    private final Settings settings;
    private final List<Part> parts = new ArrayList<>();
    private final Matrix4d base = new Matrix4d();
    private Location lastLocation;

    public ModelRig(RepoPlugin plugin, BbModel model, Settings settings) {
        this.plugin = plugin;
        this.model = model;
        this.settings = settings;
    }

    public BbModel model() { return model; }

    /**
     * Spawns the displays at {@code feet}; they are hidden from {@code owner} unless render.own-model-visible.
     * Every failure is thrown, not skipped.
     */
    public void spawn(Location feet, Player owner) {
        Location at = flat(feet);
        float size = (float) (Math.max(model.boundsMax[0] - model.boundsMin[0], Math.max(model.boundsMax[1], model.boundsMax[2] - model.boundsMin[2])) / 16.0 * settings.modelScale * 2 + 2);
        for (Bone bone : model.bones) {
            for (boolean emissive : new boolean[] {false, true}) {
                if (!ItemModelWriter.hasFaces(model, bone, emissive)) continue;
                NamespacedKey key = NamespacedKey.fromString(ItemModelWriter.itemId(model, bone, emissive));
                if (key == null) throw new IllegalStateException("bad item model id " + ItemModelWriter.itemId(model, bone, emissive));
                ItemStack stack = new ItemStack(Material.PAPER);
                ItemMeta meta = stack.getItemMeta();
                meta.setItemModel(key);
                stack.setItemMeta(meta);
                ItemDisplay display = at.getWorld().spawn(at, ItemDisplay.class, d -> {
                    d.setPersistent(false);
                    d.setInvulnerable(true);
                    d.setGravity(false);
                    d.setItemStack(stack);
                    d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
                    d.setInterpolationDuration(settings.smoothingTicks);
                    d.setInterpolationDelay(0);
                    d.setTeleportDuration(settings.smoothingTicks);
                    d.setViewRange((float) settings.viewRange);
                    d.setDisplayWidth(size);
                    d.setDisplayHeight(size);
                    if (emissive) d.setBrightness(new Display.Brightness(15, 15));
                });
                if (!settings.ownModelVisible) owner.hideEntity(plugin, display);
                parts.add(new Part(bone, display));
            }
        }
        lastLocation = at.clone();
    }

    public boolean spawned() { return !parts.isEmpty(); }

    /**
     * Moves and poses the model.
     *
     * @param feet where the player stands
     * @param yaw  the body's yaw in Minecraft degrees
     */
    public void update(Location feet, float yaw, Pose[] poses) {
        if (parts.isEmpty()) return;
        Location at = flat(feet);
        Matrix4d[] chains = Skeleton.chains(model, poses);
        // Blockbench models face north (-Z); Minecraft yaw 0 faces south (+Z)
        double facing = settings.modelFacingSouth ? -Math.toRadians(yaw) : Math.PI - Math.toRadians(yaw);
        base.identity().rotateY(facing).scale(settings.modelScale);
        boolean moved = lastLocation == null || lastLocation.getWorld() != at.getWorld() || lastLocation.distanceSquared(at) > 1e-6;
        Matrix4d m = new Matrix4d();
        Matrix4f f = new Matrix4f();
        float[] values = new float[16];
        for (Part part : parts) {
            ItemDisplay d = part.display;
            if (!d.isValid()) continue;
            m.set(base).mul(Skeleton.display(part.bone, chains[part.bone.index]));
            f.set(m).get(values);
            boolean changed = !part.sent;
            for (int i = 0; i < 16 && !changed; i++) changed = Math.abs(values[i] - part.last[i]) > 1e-4f;
            if (moved) d.teleport(at);
            if (changed) {
                d.setInterpolationDelay(0);
                d.setTransformationMatrix(f);
                System.arraycopy(values, 0, part.last, 0, 16);
                part.sent = true;
            }
        }
        if (moved) lastLocation = at.clone();
    }

    public void remove() {
        for (Part p : parts) if (p.display.isValid()) p.display.remove();
        parts.clear();
    }

    /** True when every display entity still exists. */
    public boolean intact() {
        for (Part p : parts) if (!p.display.isValid()) return false;
        return true;
    }

    /** The display entities never rotate: the body's yaw is in their transformation, so the location's own yaw and pitch must be 0. */
    private static Location flat(Location l) { return new Location(l.getWorld(), l.getX(), l.getY(), l.getZ(), 0f, 0f); }
}
