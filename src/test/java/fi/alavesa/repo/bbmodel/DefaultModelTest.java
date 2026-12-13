package fi.alavesa.repo.bbmodel;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/** The model shipped in the jar must satisfy exactly what the plugin asks of player.bbmodel. */
class DefaultModelTest {

    static BbModel load() throws IOException, ModelException {
        try (InputStream in = DefaultModelTest.class.getClassLoader().getResourceAsStream("defaults/player.bbmodel")) {
            assertNotNull(in, "defaults/player.bbmodel is not in the resources");
            return BbModelParser.parse("player", "player.bbmodel", new String(in.readAllBytes(), StandardCharsets.UTF_8), "auto");
        }
    }

    private static Set<String> animated(BbModel m, String animation) {
        return m.animation(animation).channels.entrySet().stream().filter(e -> !e.getValue().isEmpty()).map(e -> e.getKey().key).collect(Collectors.toSet());
    }

    @Test
    void passesTheRules() throws Exception {
        BbModel m = load();
        ModelRules.require(m);
        assertTrue(m.warnings.isEmpty(), m.warnings.toString());
        assertNotNull(m.bone(ModelRules.HEAD_BONE));
        assertEquals(Set.of("idle", "walk", "speak", "interact"), m.animations.keySet());
    }

    @Test
    void isAPlayerSizedModel() throws Exception {
        BbModel m = load();
        assertEquals(32, m.boundsMax[1], 1e-9);          // 32 px tall; model.scale 0.9375 makes that 1.8 blocks
        assertEquals(-8, m.boundsMin[0], 1e-9);
        assertEquals(8, m.boundsMax[0], 1e-9);
        assertEquals(0, m.boundsMin[1], 1e-9);
    }

    @Test
    void speakOnlyMovesTheMouthAndInteractOnlyTheRightArm() throws Exception {
        BbModel m = load();
        assertEquals(Set.of("mouth"), animated(m, "speak"));
        assertEquals(Set.of("right_arm"), animated(m, "interact"));
        assertEquals(BbModel.Loop.LOOP, m.animation("speak").loop);
        assertEquals(BbModel.Loop.ONCE, m.animation("interact").loop);
        assertEquals(BbModel.Loop.LOOP, m.animation("walk").loop);
        assertEquals(BbModel.Loop.LOOP, m.animation("idle").loop);
    }

    @Test
    void walkSwingsTheLimbsAgainstEachOther() throws Exception {
        BbModel m = load();
        assertTrue(animated(m, "walk").containsAll(Set.of("right_leg", "left_leg", "right_arm", "left_arm")));
        var out = Pose.rest(m);
        Sampler.sample(m, m.animation("walk"), 0.25, out);
        double rightLeg = out[m.bone("right_leg").index].rotation[0], leftLeg = out[m.bone("left_leg").index].rotation[0];
        double rightArm = out[m.bone("right_arm").index].rotation[0], leftArm = out[m.bone("left_arm").index].rotation[0];
        assertEquals(-leftLeg, rightLeg, 1e-6);
        assertTrue(rightLeg * leftArm > 0, "the left arm swings with the right leg");
        assertTrue(rightLeg * rightArm < 0, "the right arm swings against the right leg");
        assertTrue(Math.abs(rightLeg) > 30);
    }

    @Test
    void theMouthMovesDownWhileSpeaking() throws Exception {
        BbModel m = load();
        var out = Pose.rest(m);
        Sampler.sample(m, m.animation("speak"), 0.1, out);
        assertTrue(out[m.bone("mouth").index].position[1] < -0.5);
        Sampler.sample(m, m.animation("speak"), 0.0, out);
        assertEquals(0, out[m.bone("mouth").index].position[1], 1e-9);
    }

    @Test
    void aModelWithoutAnAnimationIsRejected() throws Exception {
        BbModel m = load();
        m.animations.remove("speak");
        ModelException e = assertThrows(ModelException.class, () -> ModelRules.require(m));
        assertTrue(e.getMessage().contains("'speak'"), e.getMessage());
    }
}
