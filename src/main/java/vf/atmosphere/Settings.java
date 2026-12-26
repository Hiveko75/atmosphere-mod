package vf.atmosphere;

import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/** config/atmosphere.properties. Read and written on the client thread only. */
final class Settings {
    private Path file;
    boolean sandstorm = true;
    boolean rainRings = true;
    /** The haze in the air. Left to the mod Atmospherics while that is installed. */
    boolean netherHaze = true, endHaze = true, overworldHaze = true;
    /** The game's clouds with soft edges, and the sun's and the moon's light on them (which uses the soft clouds). */
    boolean softClouds = true, cloudLight = true;
    /** The band of colour around the horizon, black rain in the pale garden, sun and moon faintly visible in rain. */
    boolean hazeRing = true, blackRain = true, sunInRain = true;
    /** Amounts from 0 to 1 (0 to 100 in the file). */
    float stormGrains = 1, groundGrains = 1, floatingDust = 1;
    /**
     * End Veil's stars: false, they reach the shader as a small picture; true, they are tables inside the shader
     * (end_veil_stars=tables in the file). Both draw the same sky; the tables are kept to compare the two.
     */
    boolean endVeilStarTables;
    /**
     * The dust in the air and the haze: true, a tick's data is written to the graphics card once and stays there;
     * false, it is written anew on every frame, as before (gpu_upload=frame in the file). Both draw the same
     * picture; the old way is kept to compare the two and as a way out.
     */
    boolean residentBuffers = true;
    /**
     * The End flash while End Veil draws the End sky: true, it lights the veil from behind (the shader does it and
     * the game's flash picture is left out); false, the game draws its picture on top of the veil, as before
     * (end_flash=game in the file).
     */
    boolean endFlashInVeil = true;

    /** Looked up on first use, so that making a Settings object needs no running game. */
    private Path file() {
        if (file == null) file = FabricLoader.getInstance().getConfigDir().resolve("atmosphere.properties");
        return file;
    }

    void load() {
        Path file = file();
        if (!Files.isRegularFile(file)) {
            save();
            return;
        }
        Properties p = new Properties();
        try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            p.load(in);
        } catch (IOException | IllegalArgumentException e) {
            Atmosphere.LOG.warn("Could not read {}, keeping the current settings", file, e);
            return;
        }
        sandstorm = !"false".equalsIgnoreCase(p.getProperty("sandstorm", Boolean.toString(sandstorm)).trim());
        rainRings = !"false".equalsIgnoreCase(p.getProperty("rain_rings", Boolean.toString(rainRings)).trim());
        netherHaze = flag(p, "nether_haze", netherHaze);
        endHaze = flag(p, "end_haze", endHaze);
        overworldHaze = flag(p, "overworld_haze", overworldHaze);
        softClouds = flag(p, "soft_clouds", softClouds);
        cloudLight = flag(p, "cloud_light", cloudLight);
        hazeRing = flag(p, "haze_ring", hazeRing);
        blackRain = flag(p, "black_rain", blackRain);
        sunInRain = flag(p, "sun_in_rain", sunInRain);
        stormGrains = amount(p, "storm_grains", stormGrains);
        groundGrains = amount(p, "ground_grains", groundGrains);
        floatingDust = amount(p, "floating_dust", floatingDust);
        endVeilStarTables = "tables".equalsIgnoreCase(p.getProperty("end_veil_stars", endVeilStarTables ? "tables" : "texture").trim());
        residentBuffers = !"frame".equalsIgnoreCase(p.getProperty("gpu_upload", residentBuffers ? "tick" : "frame").trim());
        endFlashInVeil = !"game".equalsIgnoreCase(p.getProperty("end_flash", endFlashInVeil ? "veil" : "game").trim());
    }

    /** Anything but "false" is on, as with the other switches. */
    private static boolean flag(Properties p, String key, boolean current) {
        return !"false".equalsIgnoreCase(p.getProperty(key, Boolean.toString(current)).trim());
    }

    private float amount(Properties p, String key, float current) {
        String text = p.getProperty(key);
        if (text == null) return current;
        try {
            float percent = Float.parseFloat(text.trim());
            return Float.isNaN(percent) ? current : Math.max(0f, Math.min(100f, percent)) / 100f;
        } catch (NumberFormatException e) {
            Atmosphere.LOG.warn("{} in {} is not a number: {}", key, file, text);
            return current;
        }
    }

    void save() {
        Properties p = new Properties();
        p.setProperty("sandstorm", Boolean.toString(sandstorm));
        p.setProperty("rain_rings", Boolean.toString(rainRings));
        p.setProperty("nether_haze", Boolean.toString(netherHaze));
        p.setProperty("end_haze", Boolean.toString(endHaze));
        p.setProperty("overworld_haze", Boolean.toString(overworldHaze));
        p.setProperty("soft_clouds", Boolean.toString(softClouds));
        p.setProperty("cloud_light", Boolean.toString(cloudLight));
        p.setProperty("haze_ring", Boolean.toString(hazeRing));
        p.setProperty("black_rain", Boolean.toString(blackRain));
        p.setProperty("sun_in_rain", Boolean.toString(sunInRain));
        p.setProperty("storm_grains", Integer.toString(Math.round(stormGrains * 100)));
        p.setProperty("ground_grains", Integer.toString(Math.round(groundGrains * 100)));
        p.setProperty("floating_dust", Integer.toString(Math.round(floatingDust * 100)));
        p.setProperty("end_veil_stars", endVeilStarTables ? "tables" : "texture");
        p.setProperty("gpu_upload", residentBuffers ? "tick" : "frame");
        p.setProperty("end_flash", endFlashInVeil ? "veil" : "game");
        Path file = file();
        try {
            Files.createDirectories(file.getParent());
            try (Writer out = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
                p.store(out, "Atmosphere. sandstorm, rain_rings, nether_haze, end_haze, overworld_haze, soft_clouds, cloud_light, haze_ring, black_rain and sun_in_rain: true or false. The three amounts: 0 to 100 (percent). end_veil_stars: texture or tables. gpu_upload: tick or frame. end_flash: veil or game.");
            }
        } catch (IOException e) {
            Atmosphere.LOG.warn("Could not write {}", file, e);
        }
    }
}
