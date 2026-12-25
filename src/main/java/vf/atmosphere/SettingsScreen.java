package vf.atmosphere;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OptionsSubScreen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.packs.repository.PackRepository;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The settings screen, built on the game's own options screen as in Presentation Tweaks: a title, one wide widget
 * per setting in a list that scrolls when the window is short, and Done. Every widget's tooltip says what the
 * setting does. A change is used at once. Switches and amounts are written to config/atmosphere.properties; the
 * parts that are resource packs inside the mod are switched in the game's list of resource packs. Opened from Mod Menu's
 * Configure button or with /atmosphere settings. Names and tooltips are those of the Atmosphere resource pack.
 */
public final class SettingsScreen extends OptionsSubScreen {
    /** As wide as the game's own full-width option buttons (two columns of 150 and the gap of 10). */
    private static final int WIDTH = 310;

    public SettingsScreen(Screen parent) {
        super(parent, Minecraft.getInstance().options, Component.translatable("config.vf_atmosphere.header"));
    }

    @Override
    protected void addOptions() {
        Settings settings = Atmosphere.settings();
        PackRepository packs = minecraft.getResourcePackRepository();
        // Sky, fog and haze are left to the mod Atmospherics while that is installed, so their switches are not shown then.
        if (!Atmosphere.atmosphericsInstalled()) row(pack(packs, "sky_and_fog", Sky.PACK_ID));
        // These three came from Presentation Tweaks. The ring is left to Atmospherics while that is installed.
        if (!Atmosphere.olderPresentationTweaks()) {
            if (!Atmosphere.atmosphericsInstalled()) {
                row(toggle("haze_ring", false, () -> settings.hazeRing, on -> {
                    settings.hazeRing = on;
                    settings.save();
                }));
            }
            row(toggle("sun_in_rain", () -> settings.sunInRain, on -> {
                settings.sunInRain = on;
                settings.save();
            }));
            row(toggle("black_rain", () -> settings.blackRain, on -> {
                settings.blackRain = on;
                settings.save();
            }));
        }
        row(toggle("soft_clouds", () -> settings.softClouds, on -> {
            settings.softClouds = on;
            settings.save();
        }));
        row(toggle("cloud_light", () -> settings.cloudLight, on -> {
            settings.cloudLight = on;
            settings.save();
        }));
        row(pack(packs, "rain", Water.RAIN_LOOK));
        row(toggle("rain_rings", () -> settings.rainRings, on -> {
            settings.rainRings = on;
            settings.save();
        }));
        row(toggle("sandstorm", () -> settings.sandstorm, on -> {
            settings.sandstorm = on;
            settings.save();
        }));
        row(new Amount("storm_grains", settings.stormGrains, v -> settings.stormGrains = v));
        row(new Amount("ground_grains", settings.groundGrains, v -> settings.groundGrains = v));
        row(new Amount("floating_dust", settings.floatingDust, v -> settings.floatingDust = v));
        row(pack(packs, "bubbles", Water.BUBBLES));
        if (!Atmosphere.atmosphericsInstalled()) {
            row(toggle("nether_haze", () -> settings.netherHaze, on -> {
                settings.netherHaze = on;
                settings.save();
            }));
            row(toggle("end_haze", () -> settings.endHaze, on -> {
                settings.endHaze = on;
                settings.save();
            }));
            row(toggle("overworld_haze", () -> settings.overworldHaze, on -> {
                settings.overworldHaze = on;
                settings.save();
            }));
        }
        row(pack(packs, "end_veil", EndVeilRenderer.PACK_ID));
        // Only with the mod Atmospherics: it takes its settings from a resource pack when a world is joined.
        if (FabricLoader.getInstance().isModLoaded("atmospherics")) row(pack(packs, "atmospherics_preset", Atmosphere.ATMOSPHERICS_PRESET));
    }

    private void row(AbstractWidget widget) {
        if (widget != null) list.addSmall(List.of(widget));
    }

    /**
     * A switch for one of the resource packs inside the mod. Switching it saves the list of resource packs and
     * loads them again, as the game's own Resource Packs screen does.
     */
    private Button pack(PackRepository packs, String key, String id) {
        if (!packs.isAvailable(id)) return null;
        return toggle(key, () -> packs.getSelectedIds().contains(id), on -> {
            if (on ? packs.addPack(id) : packs.removePack(id)) minecraft.options.updateResourcePacks(packs);
        });
    }

    private static Component name(String key) {
        return Component.translatable("config.vf_atmosphere." + key);
    }

    private static Tooltip tooltip(String key) {
        return Tooltip.create(Component.translatable("config.vf_atmosphere." + key + ".tooltip"));
    }

    private static Button toggle(String key, Supplier<Boolean> get, Consumer<Boolean> set) {
        return toggle(key, true, get, set);
    }

    /** described: the switch has a text of its own to explain it. */
    private static Button toggle(String key, boolean described, Supplier<Boolean> get, Consumer<Boolean> set) {
        Supplier<Component> label = () -> CommonComponents.optionNameValue(name(key),
            get.get() ? CommonComponents.OPTION_ON : CommonComponents.OPTION_OFF);
        return Button.builder(label.get(), button -> {
            set.accept(!get.get());
            Atmosphere.settingsChanged();
            button.setMessage(label.get());
        }).width(WIDTH).tooltip(described ? tooltip(key) : null).build();
    }

    /** An amount from 0 to 100 % in steps of 5. */
    private static final class Amount extends AbstractSliderButton {
        private final String key;
        private final Consumer<Float> set;
        private int saved;

        Amount(String key, float amount, Consumer<Float> set) {
            super(0, 0, WIDTH, 20, Component.empty(), Math.round(amount * 20) / 20.0);
            this.key = key;
            this.set = set;
            this.saved = percent();
            setTooltip(tooltip(key));
            updateMessage();
        }

        private int percent() {
            return (int) Math.round(value * 20) * 5;
        }

        @Override
        protected void updateMessage() {
            setMessage(CommonComponents.optionNameValue(name(key),
                Component.translatable("config.vf_atmosphere.percent", percent())));
        }

        @Override
        protected void applyValue() {
            int percent = percent();
            value = percent / 100.0;
            if (percent == saved) return;
            saved = percent;
            set.accept((float) value);
            Atmosphere.settings().save();
        }
    }
}
