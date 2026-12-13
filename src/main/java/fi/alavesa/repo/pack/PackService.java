package fi.alavesa.repo.pack;

import fi.alavesa.repo.RepoPlugin;
import fi.alavesa.repo.bbmodel.BbModel;
import fi.alavesa.repo.bbmodel.BbModelParser;
import fi.alavesa.repo.bbmodel.ModelException;
import fi.alavesa.repo.bbmodel.ModelRules;
import fi.alavesa.repo.config.Settings;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * Reads the player model, builds the pack, hosts it and sends it. Everything slow runs on a worker thread; the result is
 * handed back on the server thread. The pack is sent as a REQUIRED pack by default: the model and the voice are in it.
 */
public final class PackService {

    /** The pack's identity on the client: a re-send with the same id replaces the old copy. */
    public static final UUID PACK_ID = UUID.nameUUIDFromBytes("repo:pack".getBytes(StandardCharsets.UTF_8));
    /** The model's id in the pack and in the item model ids. */
    public static final String MODEL_ID = "player";

    /** The state after a build. */
    public record Snapshot(BbModel model, String sha1, byte[] zip, boolean rebuilt) { }

    private final RepoPlugin plugin;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "REPO-pack-build");
        t.setDaemon(true);
        return t;
    });
    private PackServer server;
    private volatile Snapshot snapshot;
    private volatile String url = "";

    public PackService(RepoPlugin plugin) { this.plugin = plugin; }

    public Snapshot snapshot() { return snapshot; }

    /** The URL clients download from; empty before the first build finished. */
    public String url() { return url; }

    /** Starts the HTTP server (server thread). */
    public void start(Settings s) throws IOException {
        server = new PackServer(s.bindAddress, s.httpPort);
        plugin.getLogger().info("Resource pack server listening on " + s.bindAddress + ":" + s.httpPort + "; clients download http://" + host(s) + ":" + s.httpPort + "/pack.zip");
        plugin.getLogger().info("Firewall: TCP port " + s.httpPort + " must be reachable by players (open it in the host's firewall / port forwarding).");
    }

    public void stop() {
        if (server != null) server.stop();
        worker.shutdownNow();
    }

    /**
     * Re-reads the model, rebuilds the pack when an input changed and serves it. The future completes on a worker thread;
     * hop to the server thread before touching Bukkit. It fails (with the reason as the message) when the model is
     * missing, unreadable or lacks an animation: nothing is substituted.
     */
    public CompletableFuture<Snapshot> rebuild(Settings s) {
        Path data = plugin.getDataFolder().toPath();
        String version = plugin.getPluginMeta().getVersion();
        return CompletableFuture.supplyAsync(() -> {
            try {
                BbModel model = loadModel(data, s);
                PackBuilder.Result r = PackBuilder.build(data, s, version, model, staticPack());
                Snapshot snap = new Snapshot(model, r.sha1(), r.zip(), r.rebuilt());
                if (server != null) server.serve(r.zip());
                this.url = "http://" + host(s) + ":" + s.httpPort + "/pack.zip?v=" + r.sha1();
                this.snapshot = snap;
                return snap;
            } catch (IOException | ModelException e) {
                throw new CompletionException(e);
            }
        }, worker);
    }

    /** Sends the pack to a player. Server thread. */
    public void send(Player player) {
        Snapshot snap = snapshot;
        if (snap == null) {
            plugin.getLogger().severe("Cannot send the resource pack to " + player.getName() + ": the pack has not been built (see the earlier errors).");
            return;
        }
        Settings s = plugin.settings();
        player.setResourcePack(PACK_ID, url, HexFormat.of().parseHex(snap.sha1()), s.packPrompt.isEmpty() ? null : Component.text(s.packPrompt), s.packRequired);
    }

    public void sendToAll() {
        for (Player p : Bukkit.getOnlinePlayers()) send(p);
    }

    // ------------------------------------------------------------------ inputs

    private BbModel loadModel(Path data, Settings s) throws IOException, ModelException {
        Path file = data.resolve("models").resolve(s.modelFile + ".bbmodel");
        if (!Files.isRegularFile(file)) throw new IOException(file + " does not exist. Put the Blockbench file there and run /repo reload.");
        BbModel model = BbModelParser.parse(MODEL_ID, file.getFileName().toString(), Files.readString(file), s.signMode);
        for (String w : model.warnings) plugin.getLogger().warning("Model " + model.fileName + ": " + w);
        if (s.debug) for (String n : model.notes) plugin.getLogger().info("[debug] Model " + model.fileName + ": " + n);
        ModelRules.require(model);
        return model;
    }

    /** The plugin's own pack files (the voice sounds), path in the pack -> bytes. */
    private Map<String, byte[]> staticPack() throws IOException {
        Map<String, byte[]> out = new LinkedHashMap<>();
        try (JarFile jar = new JarFile(plugin.jarFile())) {
            for (JarEntry entry : Collections.list(jar.entries())) {
                String name = entry.getName();
                if (entry.isDirectory() || !name.startsWith("pack/")) continue;
                try (var in = jar.getInputStream(entry)) { out.put(name.substring("pack/".length()), in.readAllBytes()); }
            }
        }
        if (out.isEmpty()) throw new IOException("the plugin jar contains no pack/ files");
        return out;
    }

    /** resource-pack.public-host, else server-ip, else this machine's first site-local address. */
    private String host(Settings s) {
        if (!s.publicHost.isBlank()) return s.publicHost;
        String ip = Bukkit.getIp();
        if (ip != null && !ip.isBlank()) return ip;
        try {
            for (NetworkInterface nic : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!nic.isUp() || nic.isLoopback()) continue;
                for (InetAddress a : Collections.list(nic.getInetAddresses())) {
                    if (a instanceof java.net.Inet4Address && a.isSiteLocalAddress()) return a.getHostAddress();
                }
            }
        } catch (java.net.SocketException e) {
            throw new java.io.UncheckedIOException("cannot read the network interfaces to find the public host; set resource-pack.public-host", e);
        }
        throw new java.io.UncheckedIOException("cannot work out the public host of this server; set resource-pack.public-host", new IOException("no site-local IPv4 address"));
    }
}
