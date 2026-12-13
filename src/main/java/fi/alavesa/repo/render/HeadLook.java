package fi.alavesa.repo.render;

import fi.alavesa.repo.bbmodel.Pose;

/** Adds where the player looks to the head bone's pose. Pure. */
public final class HeadLook {

    private HeadLook() { }

    /**
     * Blockbench rotations: +X tips the head's front up, +Y turns it to the model's left. Minecraft pitch is positive looking
     * down and a positive yaw turn is to the player's right, so both signs flip.
     *
     * @param pitch    Minecraft pitch of the player
     * @param headTurn the head's turn against the body, positive = to the right (see {@link BodyYaw#headTurn})
     */
    public static void apply(Pose head, double pitch, double headTurn) {
        head.rotation[0] += -pitch;
        head.rotation[1] += -headTurn;
    }
}
