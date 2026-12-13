package fi.alavesa.repo.config;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;

import static org.junit.jupiter.api.Assertions.*;

class SettingsTest {

    private static YamlConfiguration shipped() {
        return YamlConfiguration.loadConfiguration(new InputStreamReader(SettingsTest.class.getClassLoader().getResourceAsStream("config.yml")));
    }

    @Test
    void theShippedConfigIsValid() {
        Settings s = Settings.read(shipped());
        assertEquals(10.0, s.ttsRange);
        assertTrue(s.walkOnly);
        assertEquals("player", s.modelFile);
        assertTrue(s.packRequired);
    }

    @Test
    void aMissingOptionNamesItself() {
        YamlConfiguration c = shipped();
        c.set("tts.range", null);
        var e = assertThrows(Settings.ConfigException.class, () -> Settings.read(c));
        assertTrue(e.getMessage().contains("tts.range"), e.getMessage());
    }

    @Test
    void anOutOfRangeValueIsAnError() {
        YamlConfiguration c = shipped();
        c.set("tts.pitch", 5.0);
        var e = assertThrows(Settings.ConfigException.class, () -> Settings.read(c));
        assertTrue(e.getMessage().contains("tts.pitch"), e.getMessage());
    }

    @Test
    void aModelFileIsAPlainName() {
        YamlConfiguration c = shipped();
        c.set("model.file", "../evil");
        assertThrows(Settings.ConfigException.class, () -> Settings.read(c));
    }

    @Test
    void smoothingShorterThanTheUpdateIntervalIsRejected() {
        YamlConfiguration c = shipped();
        c.set("render.update-interval-ticks", 4);
        c.set("render.smoothing-ticks", 2);
        assertThrows(Settings.ConfigException.class, () -> Settings.read(c));
    }

    @Test
    void theVoiceFallsOffWithDistanceAndEndsAtTheRange() {
        double range = 10, ref = 2;
        assertEquals(1.0, Settings.gain(0, range, ref), 1e-9);
        assertEquals(1.0, Settings.gain(2, range, ref), 1e-9);              // inside the reference distance: full volume
        assertEquals(0.5, Settings.gain(4, range, ref), 1e-9);              // inverse distance
        assertEquals(0.25, Settings.gain(8, range, ref), 1e-9);             // start of the last 20%: not yet faded
        assertEquals(0.0, Settings.gain(10, range, ref), 1e-9);
        assertEquals(0.0, Settings.gain(15, range, ref), 1e-9);
        assertTrue(Settings.gain(9, range, ref) < Settings.gain(8, range, ref));
        double previous = 2;
        for (double d = 0; d < 10; d += 0.1) {
            double g = Settings.gain(d, range, ref);
            assertTrue(g <= previous + 1e-9, "never gets louder with distance: " + d);
            previous = g;
        }
    }
}
