package fi.alavesa.repo.render;

import fi.alavesa.repo.bbmodel.BbModel;
import fi.alavesa.repo.bbmodel.BbModel.Animation;
import fi.alavesa.repo.bbmodel.BbModel.Bone;
import fi.alavesa.repo.bbmodel.ModelRules;
import fi.alavesa.repo.bbmodel.Pose;
import fi.alavesa.repo.bbmodel.Sampler;

/**
 * The four clips of a player, in two layers. Pure: no Bukkit, driven by {@link #advance(double)}.
 * <ul>
 *   <li>Base layer: {@code idle} while the player stands, {@code walk} while they walk, crossfaded.</li>
 *   <li>Overlays: {@code speak} while the player is speaking and {@code interact} when they interact with something.
 *       An overlay overrides the bones it has keyframes for (the mouth, the swinging arm) and leaves every other bone to the
 *       base layer, so a player can walk and speak at the same time. Overlays fade in and out.</li>
 * </ul>
 */
public final class PlayerAnimator {

    /** One overlay clip: how strongly it overrides the base layer (0..1) and where it is in time. */
    private static final class Overlay {
        final Animation animation;
        double time, weight;
        boolean wanted;

        Overlay(Animation animation) { this.animation = animation; }

        boolean live() { return weight > 0 || wanted; }
    }

    private final BbModel model;
    private final AnimationPlayer base;
    private final Animation walk;
    private final Overlay speak, interact;
    private final double fadeSeconds;
    private final Pose[] scratch;
    private boolean walking;

    /**
     * @param crossfadeTicks between idle and walk
     * @param fadeTicks      how long an overlay takes to fade in and out (0 = at once)
     * @throws IllegalArgumentException when the model lacks one of the four animations
     */
    public PlayerAnimator(BbModel model, int crossfadeTicks, int fadeTicks) {
        this.model = model;
        this.base = new AnimationPlayer(model, crossfadeTicks);
        this.walk = require(model, ModelRules.WALK);
        require(model, ModelRules.IDLE);
        this.speak = new Overlay(require(model, ModelRules.SPEAK));
        this.interact = new Overlay(require(model, ModelRules.INTERACT));
        this.fadeSeconds = fadeTicks / 20.0;
        this.scratch = Pose.rest(model);
        base.play(ModelRules.IDLE, false);
    }

    private static Animation require(BbModel model, String name) {
        Animation a = model.animation(name);
        if (a == null) throw new IllegalArgumentException(model.fileName + " has no animation '" + name + "'");
        return a;
    }

    /**
     * @param walking     true while the player walks, false while they stand
     * @param walkSpeed   playback speed of the walk clip (1 = as authored); ignored while standing
     */
    public void setWalking(boolean walking, double walkSpeed) {
        this.walking = walking;
        base.play(walking ? ModelRules.WALK : ModelRules.IDLE, false);
        base.setSpeed(walking ? walkSpeed : 1);
    }

    /** True while the speak overlay is wanted; the clip loops for as long as it is. */
    public void setSpeaking(boolean speaking) { speak.wanted = speaking; }

    /** Plays the interact clip once from its start (again from the start when it is already playing). */
    public void interact() {
        interact.time = 0;
        interact.wanted = true;
    }

    public boolean walking() { return walking; }

    public boolean speaking() { return speak.live(); }

    public boolean interacting() { return interact.live(); }

    public void advance(double dt) {
        base.advance(dt);
        step(speak, dt, speak.wanted);
        // interact is a play-once clip: it is wanted until its fade-out has to start
        if (interact.wanted && interact.time >= interact.animation.length - Math.min(fadeSeconds, interact.animation.length / 2)) interact.wanted = false;
        step(interact, dt, interact.wanted);
    }

    private void step(Overlay o, double dt, boolean wanted) {
        if (!o.live()) return;
        o.time += dt;
        double rate = fadeSeconds <= 0 ? 1 : dt / fadeSeconds;
        o.weight = wanted ? Math.min(1, o.weight + rate) : Math.max(0, o.weight - rate);
        if (o.weight <= 0 && !wanted) o.time = 0;
    }

    /** The bones' poses now. The returned array is reused by the next call. */
    public Pose[] pose() {
        Pose[] poses = base.pose();
        apply(poses, interact);
        apply(poses, speak);
        return poses;
    }

    private void apply(Pose[] poses, Overlay o) {
        if (o.weight <= 0) return;
        Sampler.sample(model, o.animation, o.time, scratch);
        for (Bone bone : o.animation.channels.keySet()) {
            if (o.animation.channels.get(bone).isEmpty()) continue;
            poses[bone.index].lerp(scratch[bone.index], o.weight);
        }
    }

    /** Walk clip, for tests. */
    Animation walkClip() { return walk; }
}
