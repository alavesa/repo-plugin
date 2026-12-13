package fi.alavesa.repo;

import fi.alavesa.repo.bbmodel.BbModel;
import fi.alavesa.repo.command.RepoCommand;
import fi.alavesa.repo.config.Settings;
import fi.alavesa.repo.interact.InteractListener;
import fi.alavesa.repo.movement.WalkOnly;
import fi.alavesa.repo.pack.PackService;
import fi.alavesa.repo.render.PlayerModels;
import fi.alavesa.repo.speech.ChatListener;
import fi.alavesa.repo.speech.SpeechService;
import fi.alavesa.repo.voice.Pronouncer;
import fi.alavesa.repo.voice.Voice;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

/**
 * REPO: every player's body is replaced by the Blockbench model in models/player.bbmodel (drawn by display entities from a
 * generated resource pack, animated idle / walk / speak / interact), chat is read out loud by the phoneme voice SCP-049 and
 * SCP-079 use to the players within 10 blocks, and survival and adventure players can only walk.
 */
public final class RepoPlugin extends JavaPlugin implements Listener {

    /** The model shipped in the jar; written to models/ when it is not there yet. */
    private static final String DEFAULT_MODEL = "defaults/player.bbmodel";

    private volatile Settings settings;
    private PackService packs;
    private PlayerModels models;
    private SpeechService speech;
    private WalkOnly walkOnly;
    private final Voice voice = new Voice();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        try {
            settings = Settings.read(getConfig());
        } catch (Settings.ConfigException e) {
            getLogger().severe(e.getMessage());
            getLogger().severe("REPO is disabled until config.yml is fixed.");
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }
        try {
            Files.createDirectories(getDataFolder().toPath().resolve("models"));
            Files.createDirectories(getDataFolder().toPath().resolve("generated"));
            writeDefaultModel();
        } catch (IOException e) {
            getLogger().severe("Cannot prepare the plugin folder: " + e);
        }

        packs = new PackService(this);
        models = new PlayerModels(this);
        speech = new SpeechService(this);
        walkOnly = new WalkOnly(this);

        Bukkit.getPluginManager().registerEvents(this, this);
        Bukkit.getPluginManager().registerEvents(new ChatListener(this), this);
        Bukkit.getPluginManager().registerEvents(new InteractListener(this), this);
        Bukkit.getPluginManager().registerEvents(walkOnly, this);
        PluginCommand command = getCommand("repo");
        if (command == null) throw new IllegalStateException("plugin.yml has no command repo");
        RepoCommand handler = new RepoCommand(this);
        command.setExecutor(handler);
        command.setTabCompleter(handler);

        try {
            packs.start(settings);
        } catch (IOException e) {
            getLogger().severe("Cannot start the resource pack server on " + settings.bindAddress + ":" + settings.httpPort + ": " + e.getMessage()
                + " - change resource-pack.http-port / bind-address. Players cannot download the pack until then.");
        }
        loadVoice();
        walkOnly.start();
        models.start();
        rebuildPack(null, false);
    }

    @Override
    public void onDisable() {
        if (walkOnly != null) walkOnly.stop();
        if (models != null) models.stop();
        if (speech != null) speech.clearAll();
        if (packs != null) packs.stop();
    }

    // ------------------------------------------------------------------ parts

    public Settings settings() { return settings; }

    public PackService packs() { return packs; }

    public PlayerModels models() { return models; }

    public SpeechService speech() { return speech; }

    public Voice voice() { return voice; }

    /** The plugin's own jar (the pack files are read from it). */
    public File jarFile() { return getFile(); }

    /** The parsed player model, or null while it is not loaded (the reason is in the console). */
    public BbModel model() {
        PackService.Snapshot s = packs == null ? null : packs.snapshot();
        return s == null ? null : s.model();
    }

    // ------------------------------------------------------------------ events

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (packs.snapshot() != null) packs.send(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        models.release(event.getPlayer().getUniqueId());
        speech.clear(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        models.release(event.getPlayer().getUniqueId());
        speech.clear(event.getPlayer().getUniqueId());
    }

    // ------------------------------------------------------------------ (re)loading

    private void writeDefaultModel() throws IOException {
        Path target = getDataFolder().toPath().resolve("models").resolve("player.bbmodel");
        if (Files.exists(target)) return;
        try (InputStream in = getResource(DEFAULT_MODEL)) {
            if (in == null) throw new IOException("the plugin jar has no " + DEFAULT_MODEL);
            Files.copy(in, target);
        }
        getLogger().info("Wrote the default player model to " + target + " - edit it in Blockbench and run /repo reload.");
    }

    private void loadVoice() {
        Bukkit.getScheduler().runTaskAsynchronously(this, () -> {
            try {
                voice.install(Pronouncer.load());
            } catch (IOException e) {
                getLogger().severe("Text-to-speech cannot start, the pronunciation dictionary failed to load: " + e.getMessage());
            }
        });
    }

    /**
     * Re-reads the model, rebuilds the pack when an input changed and serves it.
     *
     * @param sender told how it went; may be null (startup)
     * @param resend send the pack to everybody online afterwards (also when nothing changed)
     */
    public CompletableFuture<PackService.Snapshot> rebuildPack(CommandSender sender, boolean resend) {
        return packs.rebuild(settings).whenComplete((snap, error) -> Bukkit.getScheduler().runTask(this, () -> {
            if (error != null) {
                Throwable cause = error.getCause() != null ? error.getCause() : error;
                getLogger().severe("The player model / resource pack could not be built: " + cause.getMessage());
                getLogger().severe((model() == null ? "Players keep their own bodies" : "The previous model stays in use") + " until this is fixed (then run /repo reload).");
                if (sender != null) sender.sendMessage("The player model / resource pack could not be built: " + cause.getMessage());
                models.refreshAll();
                return;
            }
            getLogger().info("Resource pack " + (snap.rebuilt() ? "built" : "unchanged") + ": sha1 " + snap.sha1() + ", model " + snap.model().fileName + " ("
                + snap.model().bones.size() + " bones, animations " + snap.model().animations.keySet() + "), URL " + packs.url());
            models.refreshAll();
            if (resend || snap.rebuilt()) packs.sendToAll();
            if (sender != null) sender.sendMessage("Resource pack " + (snap.rebuilt() ? "rebuilt" : "unchanged") + " (sha1 " + snap.sha1().substring(0, 8) + ").");
        }));
    }

    /** /repo reload: config.yml and the model. A config.yml with an error changes nothing. */
    public void reloadAll(CommandSender sender) {
        reloadConfig();
        try {
            settings = Settings.read(getConfig());
        } catch (Settings.ConfigException e) {
            sender.sendMessage("config.yml is invalid, nothing was reloaded: " + e.getMessage());
            getLogger().severe(e.getMessage());
            return;
        }
        models.start();
        walkOnly.start();
        rebuildPack(sender, false);
        sender.sendMessage("Reloaded config.yml; rebuilding the model and the resource pack...");
    }
}
