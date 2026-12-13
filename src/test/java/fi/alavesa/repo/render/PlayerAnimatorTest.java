package fi.alavesa.repo.render;

import fi.alavesa.repo.bbmodel.BbModel;
import fi.alavesa.repo.bbmodel.DefaultModelAccess;
import fi.alavesa.repo.bbmodel.Pose;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PlayerAnimatorTest {

    private BbModel model;
    private PlayerAnimator anim;

    @BeforeEach
    void setUp() throws Exception {
        model = DefaultModelAccess.load();
        anim = new PlayerAnimator(model, 4, 2);
    }

    private void run(double seconds) {
        for (int i = 0; i < Math.round(seconds * 20); i++) anim.advance(0.05);
    }

    private double mouthY() { return anim.pose()[model.bone("mouth").index].position[1]; }

    private double armX(String bone) { return anim.pose()[model.bone(bone).index].rotation[0]; }

    @Test
    void standingPlaysIdleAndWalkingPlaysWalk() {
        anim.setWalking(false, 1);
        run(1);
        assertFalse(anim.walking());
        assertEquals(0, armX("right_leg"), 1e-9);        // idle does not move the legs
        anim.setWalking(true, 1);
        run(1.3);
        anim.advance(0.05);
        double max = 0;
        for (int i = 0; i < 20; i++) { anim.advance(0.05); max = Math.max(max, Math.abs(armX("right_leg"))); }
        assertTrue(max > 30, "the walk clip swings the legs, max was " + max);
    }

    @Test
    void speakingMovesOnlyTheMouthAndWalkingKeepsGoing() {
        anim.setWalking(true, 1);
        run(1.5);
        anim.setSpeaking(true);
        double swing = 0, mouthMin = 0;
        for (int i = 0; i < 40; i++) {
            anim.advance(0.05);
            swing = Math.max(swing, Math.abs(armX("right_leg")));
            mouthMin = Math.min(mouthMin, mouthY());
        }
        assertTrue(swing > 30, "legs still walk while speaking");
        assertTrue(mouthMin < -0.5, "the mouth opens while speaking, lowest " + mouthMin);
    }

    @Test
    void theMouthIsShutWhenNotSpeaking() {
        anim.setSpeaking(true);
        run(0.5);
        anim.setSpeaking(false);
        run(0.3);
        assertFalse(anim.speaking());
        assertEquals(0, mouthY(), 1e-9);
    }

    @Test
    void interactSwingsTheRightArmOnceAndStops() {
        anim.setWalking(false, 1);
        run(0.5);
        assertFalse(anim.interacting());
        double before = armX("right_arm");
        anim.interact();
        double max = 0;
        for (int i = 0; i < 6; i++) { anim.advance(0.05); max = Math.max(max, armX("right_arm")); }
        assertTrue(max > 60, "the arm swings forward, max " + max);
        assertTrue(anim.interacting());
        run(0.5);
        assertFalse(anim.interacting(), "play-once: finished after its length");
        assertEquals(before, armX("right_arm"), 0.5);
        assertEquals(0, armX("left_arm"), 3.1);          // only the idle breath moves the other arm
    }

    @Test
    void interactingAgainRestartsTheSwing() {
        anim.interact();
        run(0.3);
        anim.interact();
        assertTrue(anim.interacting());
        run(0.2);
        assertTrue(anim.interacting(), "restarted at 0.3 s, so it is still playing 0.2 s later");
        run(0.4);
        assertFalse(anim.interacting());
    }

    @Test
    void anOverlayLeavesTheBaseLayersOtherBonesAlone() {
        anim.setWalking(false, 1);
        run(1);
        Pose[] without = copy(anim.pose());
        anim.setSpeaking(true);
        run(0.0);
        Pose[] with = anim.pose();
        for (var bone : model.bones) {
            if (bone.key.equals("mouth")) continue;
            assertArrayEquals(without[bone.index].rotation, with[bone.index].rotation, 1e-9, bone.key);
        }
    }

    private static Pose[] copy(Pose[] poses) {
        Pose[] out = new Pose[poses.length];
        for (int i = 0; i < poses.length; i++) {
            out[i] = new Pose();
            System.arraycopy(poses[i].position, 0, out[i].position, 0, 3);
            System.arraycopy(poses[i].rotation, 0, out[i].rotation, 0, 3);
            System.arraycopy(poses[i].scale, 0, out[i].scale, 0, 3);
        }
        return out;
    }
}
