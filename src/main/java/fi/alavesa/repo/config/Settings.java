package fi.alavesa.repo.config;

import org.bukkit.configuration.file.FileConfiguration;

import java.util.Locale;

/**
 * An immutable, validated snapshot of config.yml. A missing or out-of-range value is an error with the option's
 * name in it - nothing is replaced by another value.
 */
public final class Settings {

    public static final String NAMESPACE = "repo";

    /** Thrown by {@link #read} for an invalid config.yml. */
    public static final class ConfigException extends RuntimeException {
        public ConfigException(String message) { super(message); }
    }

    // model
    public final String modelFile, signMode;
    public final double modelScale;
    /** true: the model's front is its south side (+Z); false: north (-Z), which is Blockbench's own front. */
    public final boolean modelFacingSouth;
    // render
    public final int updateInterval, smoothingTicks, crossfadeTicks;
    public final double viewRange;
    public final boolean ownModelVisible;
    // animation
    public final double walkReferenceSpeed, walkThreshold, maxHeadTurn, bodyTurnRate;
    public final int overlayFadeTicks;
    // tts
    public final boolean ttsEnabled, hearSelf;
    public final double ttsRange, referenceDistance;
    public final float ttsVolume, ttsPitch, ttsPitchVariation;
    public final int ttsMaxLength, ttsMaxQueued;
    // movement
    public final boolean walkOnly;
    public final int regenTicks;
    // resource pack
    public final int httpPort, formatMin, formatMax;
    public final String bindAddress, publicHost, packPrompt, packDescription;
    public final boolean packRequired;
    // debug
    public final boolean debug;

    private final FileConfiguration c;

    private Settings(FileConfiguration config) {
        this.c = config;
        modelFile = fileName("model.file");
        modelScale = dbl("model.scale", 0.01, 100);
        String front = str("model.front", false).toLowerCase(Locale.ROOT);
        if (!front.equals("north") && !front.equals("south")) throw new ConfigException("model.front must be north or south (is '" + front + "')");
        modelFacingSouth = front.equals("south");
        signMode = str("model.animation-sign-mode", false).toLowerCase(Locale.ROOT);
        if (!signMode.equals("auto") && !signMode.equals("4") && !signMode.equals("5"))
            throw new ConfigException("model.animation-sign-mode must be auto, 4 or 5 (is '" + signMode + "')");

        updateInterval = integer("render.update-interval-ticks", 1, 20);
        smoothingTicks = integer("render.smoothing-ticks", 0, 20);
        if (smoothingTicks < updateInterval && smoothingTicks != 0)
            throw new ConfigException("render.smoothing-ticks (" + smoothingTicks + ") is shorter than render.update-interval-ticks (" + updateInterval + "): the model would stutter");
        crossfadeTicks = integer("render.crossfade-ticks", 0, 100);
        viewRange = dbl("render.view-range", 0.1, 16);
        ownModelVisible = bool("render.own-model-visible");

        walkReferenceSpeed = dbl("animation.walk-reference-speed", 0.1, 20);
        walkThreshold = dbl("animation.walk-threshold", 0, 20);
        maxHeadTurn = dbl("animation.max-head-turn", 0, 180);
        bodyTurnRate = dbl("animation.body-turn-rate", 1, 360);
        overlayFadeTicks = integer("animation.overlay-fade-ticks", 0, 40);

        ttsEnabled = bool("tts.enabled");
        ttsRange = dbl("tts.range", 1, 128);
        referenceDistance = dbl("tts.reference-distance", 0.1, 64);
        if (referenceDistance >= ttsRange) throw new ConfigException("tts.reference-distance must be smaller than tts.range");
        ttsVolume = (float) dbl("tts.volume", 0, 4);
        ttsPitch = (float) dbl("tts.pitch", 0.5, 2);
        ttsPitchVariation = (float) dbl("tts.pitch-variation", 0, 0.3);
        hearSelf = bool("tts.hear-self");
        ttsMaxLength = integer("tts.max-length", 1, 1000);
        ttsMaxQueued = integer("tts.max-queued", 0, 20);

        walkOnly = bool("movement.walk-only");
        regenTicks = integer("movement.regen-ticks", 0, 24000);

        httpPort = integer("resource-pack.http-port", 1, 65535);
        bindAddress = str("resource-pack.bind-address", false);
        publicHost = str("resource-pack.public-host", true);
        packRequired = bool("resource-pack.required");
        packPrompt = str("resource-pack.prompt", true);
        formatMin = integer("resource-pack.format-min", 1, 1000);
        formatMax = integer("resource-pack.format-max", 1, 1000);
        if (formatMax < formatMin) throw new ConfigException("resource-pack.format-max is lower than format-min");
        packDescription = str("resource-pack.description", true);
        debug = bool("debug.enabled");
    }

    /** @throws ConfigException when any option is missing or out of range */
    public static Settings read(FileConfiguration config) {
        return new Settings(config);
    }

    /**
     * How loud a voice is for a listener {@code distance} blocks from the speaker, 0..1: full volume inside the reference
     * distance, then reference / distance (the inverse-distance law of a point source), fading to 0 over the last 20% of
     * the range so it does not cut off. 0 from the range on.
     */
    public double gain(double distance) { return gain(distance, ttsRange, referenceDistance); }

    public static double gain(double distance, double range, double reference) {
        if (distance >= range) return 0;
        double g = distance <= reference ? 1 : reference / distance;
        double fadeStart = range * 0.8;
        if (distance > fadeStart) g *= (range - distance) / (range - fadeStart);
        return g;
    }

    // ------------------------------------------------------------------ typed reads

    private void require(String path) {
        if (!c.isSet(path)) throw new ConfigException("config.yml: '" + path + "' is missing");
    }

    private String str(String path, boolean mayBeEmpty) {
        require(path);
        String v = c.getString(path);
        if (v == null || (!mayBeEmpty && v.isBlank())) throw new ConfigException("config.yml: '" + path + "' must not be empty");
        return v;
    }

    private String fileName(String path) {
        String v = str(path, false);
        if (v.contains("/") || v.contains("\\") || v.contains("..")) throw new ConfigException("config.yml: '" + path + "' must be a plain file name (is '" + v + "')");
        return v;
    }

    private boolean bool(String path) {
        require(path);
        if (!c.isBoolean(path)) throw new ConfigException("config.yml: '" + path + "' must be true or false");
        return c.getBoolean(path);
    }

    private double dbl(String path, double min, double max) {
        require(path);
        if (!(c.isDouble(path) || c.isInt(path))) throw new ConfigException("config.yml: '" + path + "' must be a number");
        double v = c.getDouble(path);
        if (Double.isNaN(v) || v < min || v > max) throw new ConfigException("config.yml: '" + path + "' must be between " + min + " and " + max + " (is " + v + ")");
        return v;
    }

    private int integer(String path, int min, int max) {
        require(path);
        if (!c.isInt(path)) throw new ConfigException("config.yml: '" + path + "' must be a whole number");
        int v = c.getInt(path);
        if (v < min || v > max) throw new ConfigException("config.yml: '" + path + "' must be between " + min + " and " + max + " (is " + v + ")");
        return v;
    }
}
