package fi.alavesa.repo.bbmodel;

import java.util.ArrayList;
import java.util.List;

/** What the plugin needs from player.bbmodel. Pure: no Bukkit. */
public final class ModelRules {

    public static final String IDLE = "idle", WALK = "walk", SPEAK = "speak", INTERACT = "interact";
    /** The bone that follows where the player looks (pitch and the turn against the body); optional. */
    public static final String HEAD_BONE = "head";

    private ModelRules() { }

    /**
     * @throws ModelException listing everything that is wrong: a missing animation, or an animation that moves nothing
     */
    public static void require(BbModel model) throws ModelException {
        List<String> problems = new ArrayList<>();
        for (String name : new String[] {IDLE, WALK, SPEAK, INTERACT}) {
            BbModel.Animation a = model.animation(name);
            if (a == null) problems.add("no animation called '" + name + "'");
            else if (a.channels.values().stream().allMatch(BbModel.Channels::isEmpty)) problems.add("the animation '" + name + "' has no keyframes");
        }
        if (!problems.isEmpty())
            throw new ModelException(model.fileName + ": " + String.join("; ", problems) + " (animations in the file: " + model.animations.keySet() + "; the plugin plays exactly idle, walk, speak and interact)");
    }
}
