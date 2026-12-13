package fi.alavesa.repo.render;

/**
 * Where a player's body points. The head follows the mouse; the body trails it like the vanilla one: it never lags more
 * than {@code maxHeadTurn} degrees, and while the player walks it turns to face where the head looks. Pure.
 */
public final class BodyYaw {

    private final double maxHeadTurn, turnRate;
    private double body = Double.NaN;

    /** @param turnRate degrees per update the body turns towards the head while walking */
    public BodyYaw(double maxHeadTurn, double turnRate) {
        this.maxHeadTurn = maxHeadTurn;
        this.turnRate = turnRate;
    }

    /** Degrees in -180..180. */
    public static double wrap(double degrees) {
        double d = degrees % 360;
        if (d >= 180) d -= 360;
        if (d < -180) d += 360;
        return d;
    }

    /** Moves the body and returns its yaw (Minecraft degrees). The first call puts the body straight on the head. */
    public double update(double headYaw, boolean walking) {
        if (Double.isNaN(body)) body = headYaw;
        double diff = wrap(headYaw - body);
        if (walking) diff = Math.signum(diff) * Math.max(0, Math.abs(diff) - turnRate);
        // the body follows when the head has turned too far from it
        if (Math.abs(diff) > maxHeadTurn) diff = Math.signum(diff) * maxHeadTurn;
        body = wrap(headYaw - diff);
        return body;
    }

    /** The head's turn against the body in degrees, positive = the player looks to their right. */
    public double headTurn(double headYaw) { return wrap(headYaw - body); }
}
