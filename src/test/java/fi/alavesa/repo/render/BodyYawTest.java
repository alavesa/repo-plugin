package fi.alavesa.repo.render;

import fi.alavesa.repo.bbmodel.Pose;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BodyYawTest {

    @Test
    void wrapsToPlusMinus180() {
        assertEquals(-170, BodyYaw.wrap(190), 1e-9);
        assertEquals(170, BodyYaw.wrap(-190), 1e-9);
        assertEquals(0, BodyYaw.wrap(720), 1e-9);
    }

    @Test
    void theBodyStartsOnTheHeadAndTheHeadTurnsUpToTheLimit() {
        BodyYaw b = new BodyYaw(50, 25);
        assertEquals(90, b.update(90, false), 1e-9);
        assertEquals(90, b.update(120, false), 1e-9);            // 30 degrees: within the limit, the body stays
        assertEquals(30, b.headTurn(120), 1e-9);
        assertEquals(100, b.update(150, false), 1e-9);           // 60 degrees: the body is dragged along to 50
        assertEquals(50, b.headTurn(150), 1e-9);
    }

    @Test
    void whileWalkingTheBodyTurnsTowardsTheHeadAtTheTurnRate() {
        BodyYaw b = new BodyYaw(50, 25);
        b.update(0, false);
        assertEquals(0, b.update(40, false), 1e-9);              // standing: 40 degrees is allowed
        assertEquals(25, b.update(40, true), 1e-9);              // walking: 25 degrees closer
        assertEquals(40, b.update(40, true), 1e-9);
    }

    @Test
    void worksAcrossTheWrapAround() {
        BodyYaw b = new BodyYaw(50, 25);
        b.update(170, false);
        assertEquals(20, b.headTurn(-170), 1e-9);                // 170 -> -170 is a 20 degree turn to the right
    }

    @Test
    void headLookFlipsTheSigns() {
        Pose head = new Pose();
        HeadLook.apply(head, 30, 20);                           // looking down and to the right
        assertEquals(-30, head.rotation[0], 1e-9);
        assertEquals(-20, head.rotation[1], 1e-9);
    }
}
