package fi.alavesa.repo.pack;

import com.google.gson.JsonParser;
import fi.alavesa.repo.bbmodel.BbModel;
import fi.alavesa.repo.bbmodel.DefaultModelAccess;
import fi.alavesa.repo.config.Settings;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class PackBuilderTest {

    private static Settings settings() {
        return Settings.read(YamlConfiguration.loadConfiguration(new InputStreamReader(PackBuilderTest.class.getClassLoader().getResourceAsStream("config.yml"))));
    }

    private static Map<String, byte[]> voice() throws Exception {
        try (var in = PackBuilderTest.class.getClassLoader().getResourceAsStream("pack/assets/repo/sounds.json")) {
            return Map.of("assets/repo/sounds.json", in.readAllBytes());
        }
    }

    @Test
    void everyBoneGetsAnItemModelAndADefinition(@TempDir Path dir) throws Exception {
        BbModel model = DefaultModelAccess.load();
        PackBuilder.Result r = PackBuilder.build(dir, settings(), "1.0.0", model, voice());
        assertTrue(r.rebuilt());
        Path pack = dir.resolve("generated/pack");
        assertTrue(Files.isRegularFile(pack.resolve("pack.mcmeta")));
        for (BbModel.Bone bone : model.bones) {
            if (!bone.hasGeometry()) continue;
            assertTrue(Files.isRegularFile(pack.resolve("assets/repo/models/item/player/" + bone.key + ".json")), bone.key);
            var def = JsonParser.parseString(Files.readString(pack.resolve("assets/repo/items/player/" + bone.key + ".json"))).getAsJsonObject();
            assertEquals("repo:item/player/" + bone.key, def.getAsJsonObject("model").get("model").getAsString());
        }
        assertTrue(Files.isRegularFile(pack.resolve("assets/repo/textures/item/player/player.png")));
        assertTrue(Files.isRegularFile(pack.resolve("assets/repo/sounds.json")));
        var mcmeta = JsonParser.parseString(Files.readString(pack.resolve("pack.mcmeta"))).getAsJsonObject().getAsJsonObject("pack");
        assertEquals(97, mcmeta.get("min_format").getAsInt());
    }

    @Test
    void anUnchangedInputBuildsNothingAndAnEditedModelRebuilds(@TempDir Path dir) throws Exception {
        BbModel model = DefaultModelAccess.load();
        PackBuilder.Result first = PackBuilder.build(dir, settings(), "1.0.0", model, voice());
        PackBuilder.Result second = PackBuilder.build(dir, settings(), "1.0.0", model, voice());
        assertFalse(second.rebuilt());
        assertEquals(first.sha1(), second.sha1());
        model.bone("head").cubes.get(0).to[1] += 1;
        PackBuilder.Result third = PackBuilder.build(dir, settings(), "1.0.0", model, voice());
        assertTrue(third.rebuilt());
        assertNotEquals(first.sha1(), third.sha1());
    }

    @Test
    void theJarCarriesAllThirtyNineVoiceSounds() throws Exception {
        var json = JsonParser.parseString(new String(voice().get("assets/repo/sounds.json"))).getAsJsonObject();
        assertEquals(39, json.size());
        for (String key : json.keySet()) {
            String name = json.getAsJsonObject(key).getAsJsonArray("sounds").get(0).getAsJsonObject().get("name").getAsString();
            assertTrue(name.startsWith("repo:voice/"), name);
            try (var in = PackBuilderTest.class.getClassLoader().getResourceAsStream("pack/assets/repo/sounds/voice/" + name.substring("repo:voice/".length()) + ".ogg")) {
                assertNotNull(in, name);
            }
        }
    }
}
