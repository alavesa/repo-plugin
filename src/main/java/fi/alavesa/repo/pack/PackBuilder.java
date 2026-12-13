package fi.alavesa.repo.pack;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import fi.alavesa.repo.bbmodel.BbModel;
import fi.alavesa.repo.bbmodel.BbModel.Bone;
import fi.alavesa.repo.bbmodel.BbModel.Texture;
import fi.alavesa.repo.config.Settings;
import fi.alavesa.repo.util.Hashing;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;
import java.util.SortedMap;
import java.util.Comparator;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * Builds the resource pack: one item model + definition per bone of the player model, its textures, the plugin's voice
 * sounds (the static files from the jar) and pack.mcmeta. Output goes to {@code generated/}: the unzipped {@code pack/}
 * folder, {@code pack.zip}, {@code pack.sha1} and {@code inputs.sha256} (the fingerprint of everything the pack was
 * built from, so an unchanged input builds nothing).
 * <p>
 * No Bukkit API here: call it off the server thread.
 */
public final class PackBuilder {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /** What a build produced. {@code rebuilt} is false when the inputs had not changed and the existing pack was kept. */
    public record Result(byte[] zip, String sha1, boolean rebuilt) { }

    private PackBuilder() { }

    /**
     * @param staticPack the plugin's own pack files (voice sounds), path in the pack -> bytes
     * @throws IOException when a file cannot be read or written
     */
    public static Result build(Path dataFolder, Settings settings, String pluginVersion, BbModel model, Map<String, byte[]> staticPack) throws IOException {
        Path generated = dataFolder.resolve("generated");
        Files.createDirectories(generated);

        String fingerprint = fingerprint(pluginVersion, settings, model, staticPack);
        Path zipPath = generated.resolve("pack.zip"), inputsPath = generated.resolve("inputs.sha256");
        if (Files.isRegularFile(zipPath) && Files.isRegularFile(inputsPath) && Files.readString(inputsPath).trim().equals(fingerprint)) {
            byte[] zip = Files.readAllBytes(zipPath);
            return new Result(zip, Hashing.sha1Hex(zip), false);
        }

        SortedMap<String, byte[]> files = new TreeMap<>(staticPack);
        files.put("pack.mcmeta", json(mcmeta(settings)));
        String assets = "assets/" + Settings.NAMESPACE + "/";
        for (Texture t : model.textures) {
            files.put(assets + "textures/item/" + model.id + "/" + t.key + ".png", t.png);
            JsonObject mcmeta = ItemModelWriter.mcmeta(t);
            if (mcmeta != null) files.put(assets + "textures/item/" + model.id + "/" + t.key + ".png.mcmeta", json(mcmeta));
        }
        for (Bone bone : model.bones) {
            for (boolean emissive : new boolean[] {false, true}) {
                if (!ItemModelWriter.hasFaces(model, bone, emissive)) continue;
                String name = bone.key + (emissive ? "_e" : "");
                files.put(assets + "models/item/" + model.id + "/" + name + ".json", json(ItemModelWriter.model(model, bone, emissive)));
                files.put(assets + "items/" + model.id + "/" + name + ".json", json(ItemModelWriter.definition(model, bone, emissive)));
            }
        }

        // unzipped folder, then the zip
        Path folder = generated.resolve("pack");
        deleteTree(folder);
        for (Map.Entry<String, byte[]> e : files.entrySet()) {
            Path target = folder.resolve(e.getKey());
            Files.createDirectories(target.getParent());
            Files.write(target, e.getValue());
        }
        byte[] zip = DeterministicZip.write(files, true);
        Files.write(zipPath, zip);
        String sha1 = Hashing.sha1Hex(zip);
        Files.writeString(generated.resolve("pack.sha1"), sha1 + "\n");
        Files.writeString(inputsPath, fingerprint + "\n");
        return new Result(zip, sha1, true);
    }

    static JsonObject mcmeta(Settings settings) {
        JsonObject pack = new JsonObject();
        pack.addProperty("description", settings.packDescription);
        pack.addProperty("pack_format", settings.formatMin);
        pack.addProperty("min_format", settings.formatMin);
        pack.addProperty("max_format", settings.formatMax);
        JsonObject root = new JsonObject();
        root.add("pack", pack);
        return root;
    }

    private static String fingerprint(String version, Settings s, BbModel model, Map<String, byte[]> staticPack) {
        var digest = Hashing.sha256();
        update(digest, "repo-pack-v1|" + version + "|" + s.formatMin + "|" + s.formatMax + "|" + s.packDescription + "|" + s.signMode);
        update(digest, "model|" + model.id + "|" + model.fileName);
        for (Texture t : model.textures) { update(digest, t.key + "|" + t.uvWidth + "|" + t.uvHeight + "|" + t.emissive + "|" + t.frameTime); digest.update(t.png); }
        // the geometry: every bone with its cubes, so an edit of a cube changes the fingerprint even when textures do not
        for (Bone bone : model.bones) {
            update(digest, bone.key + "|" + Arrays.toString(bone.centre) + "|" + bone.fit);
            for (var cube : bone.cubes) {
                update(digest, Arrays.toString(cube.from) + Arrays.toString(cube.to) + Arrays.toString(cube.origin) + Arrays.toString(cube.rotation) + cube.inflate);
                cube.faces.forEach((dir, f) -> update(digest, dir + Arrays.toString(f.uv()) + f.texture() + f.rotation()));
            }
        }
        for (Map.Entry<String, byte[]> e : new TreeMap<>(staticPack).entrySet()) { update(digest, "static|" + e.getKey()); digest.update(e.getValue()); }
        return java.util.HexFormat.of().formatHex(digest.digest());
    }

    private static void update(java.security.MessageDigest d, String s) { d.update(s.getBytes(StandardCharsets.UTF_8)); d.update((byte) 0); }

    private static byte[] json(JsonElement e) { return GSON.toJson(e).getBytes(StandardCharsets.UTF_8); }

    private static void deleteTree(Path root) throws IOException {
        if (!Files.exists(root)) return;
        try (Stream<Path> walk = Files.walk(root)) {
            for (Path p : (Iterable<Path>) walk.sorted(Comparator.reverseOrder())::iterator) Files.delete(p);
        }
    }
}
