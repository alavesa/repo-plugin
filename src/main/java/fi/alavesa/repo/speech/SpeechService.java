package fi.alavesa.repo.speech;

import fi.alavesa.repo.RepoPlugin;
import fi.alavesa.repo.config.Settings;
import fi.alavesa.repo.voice.Pronouncer;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * Proximity text-to-speech: a chat message is turned into phonemes ({@link fi.alavesa.repo.voice.Voice}, the voice engine
 * SCP-049 and SCP-079 use) and the phonemes are played one after another, each one only to the players within tts.range of
 * the speaker, at a volume that falls off with their distance ({@link Settings#gain}).
 * <p>
 * Every listener hears the phoneme as a sound next to them, in the direction of the speaker (two blocks away, so it pans
 * left and right), because the client's own distance attenuation would stack on top of the plugin's.
 * <p>
 * While a message is being spoken {@link #speaking} is true except in the longer pauses (between sentences): the model's mouth
 * follows it. Main thread only; the ticking task runs only while somebody is speaking.
 */
public final class SpeechService {

    /** Distance at which the sound is placed from the listener's head. */
    private static final double SOUND_DISTANCE = 2.0;
    /** A pause up to this many ticks (the gap between two words) keeps the mouth moving. */
    private static final int MOUTH_BRIDGE_TICKS = 2;
    /** Quieter than this nobody can hear it; the packet is not sent. */
    private static final double AUDIBLE = 0.02;

    private static final class State {
        final Deque<Pronouncer.Step> steps = new ArrayDeque<>();
        final Deque<List<Pronouncer.Step>> waiting = new ArrayDeque<>();
        int wait;
        float wordPitch = 1f;
        boolean mouth;
    }

    private final RepoPlugin plugin;
    private final Random random = new Random();
    private final Map<UUID, State> states = new HashMap<>();
    private BukkitTask task;

    public SpeechService(RepoPlugin plugin) { this.plugin = plugin; }

    /**
     * Speaks {@code text} as {@code speaker}. It waits when the player is still saying an earlier message.
     *
     * @return false when nothing will be said (text-to-speech off, no speakable words, or the voice is not ready)
     */
    public boolean say(Player speaker, String text) {
        Settings s = plugin.settings();
        if (!s.ttsEnabled) return false;
        String spoken = text.length() > s.ttsMaxLength ? text.substring(0, s.ttsMaxLength) : text;
        List<Pronouncer.Step> steps;
        try {
            steps = plugin.voice().steps(spoken);
        } catch (IllegalStateException e) {
            plugin.getLogger().severe("Text-to-speech failed for " + speaker.getName() + "'s message: " + e.getMessage());
            return false;
        }
        if (steps.isEmpty()) return false;
        if (s.debug) plugin.getLogger().info("[debug] " + speaker.getName() + " says '" + spoken + "' (" + steps.size() + " steps)");
        State state = states.computeIfAbsent(speaker.getUniqueId(), id -> new State());
        if (!state.steps.isEmpty()) {
            if (s.ttsMaxQueued == 0) return false;
            state.waiting.addLast(steps);
            while (state.waiting.size() > s.ttsMaxQueued) state.waiting.removeFirst();
            return true;
        }
        state.steps.addAll(steps);
        state.wait = 0;
        ensureTask();
        return true;
    }

    /** True while the player's mouth should move. */
    public boolean speaking(UUID player) {
        State state = states.get(player);
        return state != null && state.mouth;
    }

    /** Stops everything the player is saying (they left, died...). */
    public void clear(UUID player) { states.remove(player); }

    public void clearAll() {
        states.clear();
        if (task != null) task.cancel();
        task = null;
    }

    private void ensureTask() {
        if (task == null) task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
    }

    private void tick() {
        for (Iterator<Map.Entry<UUID, State>> it = states.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, State> entry = it.next();
            State state = entry.getValue();
            Player speaker = Bukkit.getPlayer(entry.getKey());
            if (speaker == null || !speaker.isOnline()) { it.remove(); continue; }
            if (state.wait > 0) {
                state.wait--;
                continue;
            }
            if (state.steps.isEmpty()) {
                List<Pronouncer.Step> next = state.waiting.poll();
                if (next == null) { it.remove(); continue; }
                state.steps.addAll(next);
                state.wait = 0;
            }
            step(speaker, state);
        }
        if (states.isEmpty() && task != null) {
            task.cancel();
            task = null;
        }
    }

    /** Plays the next phoneme when its turn has come. */
    private void step(Player speaker, State state) {
        Settings s = plugin.settings();
        Pronouncer.Step step = state.steps.poll();
        state.wait = step.ticks() - 1;
        if (step.phoneme() == null) {
            // a pause: the next word gets its own slightly different pitch; only a longer one closes the mouth
            state.wordPitch = 1f + (random.nextFloat() * 2 - 1) * s.ttsPitchVariation;
            state.mouth = step.ticks() <= MOUTH_BRIDGE_TICKS && !state.steps.isEmpty();
            return;
        }
        state.mouth = true;
        float pitch = Math.max(0.5f, Math.min(2f, s.ttsPitch * state.wordPitch));
        Location from = speaker.getLocation().add(0, speaker.getEyeHeight(), 0);
        Key key = Key.key("repo", "voice." + step.phoneme());
        for (Player listener : from.getWorld().getPlayers()) {
            if (listener == speaker && !s.hearSelf) continue;
            double volume = s.ttsVolume * s.gain(listener.getEyeLocation().distance(from));
            if (volume < AUDIBLE) continue;
            Location at = soundPosition(listener, from);
            listener.playSound(Sound.sound(key, Sound.Source.VOICE, (float) volume, pitch), at.getX(), at.getY(), at.getZ());
        }
    }

    /** {@link #SOUND_DISTANCE} blocks from the listener's head, towards the speaker (straight ahead for the speaker themselves). */
    private static Location soundPosition(Player listener, Location speakerHead) {
        Location head = listener.getEyeLocation();
        if (listener.getWorld() != speakerHead.getWorld()) return head;
        Vector dir = speakerHead.toVector().subtract(head.toVector());
        if (dir.lengthSquared() < 1e-6) return head;
        return head.add(dir.normalize().multiply(SOUND_DISTANCE));
    }
}
