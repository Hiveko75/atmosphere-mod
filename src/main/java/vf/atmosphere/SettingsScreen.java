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
 * setting does. A change is used at once and written to config/atmosphere.properties. Opened from Mod Menu's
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
        list.addSmall(List.<AbstractWidget>of(toggle("sandstorm", () -> settings.sandstorm, on -> settings.sandstorm = on)));
        list.addSmall(List.<AbstractWidget>of(new Amount("storm_grains", settings.stormGrains, v -> settings.stormGrains = v)));
        list.addSmall(List.<AbstractWidget>of(new Amount("ground_grains", settings.groundGrains, v -> settings.groundGrains = v)));
        list.addSmall(List.<AbstractWidget>of(new Amount("floating_dust", settings.floatingDust, v -> settings.floatingDust = v)));
        // Only with the mod Atmospherics: it takes its settings from a resource pack when a world is joined.
        PackRepository packs = minecraft.getResourcePackRepository();
        if (FabricLoader.getInstance().isModLoaded("atmospherics") && packs.isAvailable(Atmosphere.ATMOSPHERICS_PRESET)) {
            list.addSmall(List.<AbstractWidget>of(toggle("atmospherics_preset",
                () -> packs.getSelectedIds().contains(Atmosphere.ATMOSPHERICS_PRESET), on -> {
                    if (on ? packs.addPack(Atmosphere.ATMOSPHERICS_PRESET) : packs.removePack(Atmosphere.ATMOSPHERICS_PRESET)) {
                        // saves the list of resource packs and loads them again, as the game's own screen does
                        minecraft.options.updateResourcePacks(packs);
                    }
                })));
        }
    }

    private static Component name(String key) {
        return Component.translatable("config.vf_atmosphere." + key);
    }

    private static Tooltip tooltip(String key) {
        return Tooltip.create(Component.translatable("config.vf_atmosphere." + key + ".tooltip"));
    }

    private static Button toggle(String key, Supplier<Boolean> get, Consumer<Boolean> set) {
        Supplier<Component> label = () -> CommonComponents.optionNameValue(name(key),
            get.get() ? CommonComponents.OPTION_ON : CommonComponents.OPTION_OFF);
        return Button.builder(label.get(), button -> {
            set.accept(!get.get());
            Atmosphere.settings().save();
            button.setMessage(label.get());
        }).width(WIDTH).tooltip(tooltip(key)).build();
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
