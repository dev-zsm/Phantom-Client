package com.phantom.modules.impl.render;

import com.phantom.event.impl.entity.player.TickEvent;
import com.phantom.event.impl.render.Render2DEvent;
import com.phantom.event.system.Subscribe;
import com.phantom.mixin.render.SimpleOptionAccessor;
import com.phantom.modules.Module;
import com.phantom.settings.Setting;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.world.biome.Biome;

import java.awt.Color;
import java.util.Calendar;

/** Ambience (Mio): brightness (gamma, night vision, sky light, screen tint), fixed time of day and weather. */
public class AmbienceModule extends Module {
    public static AmbienceModule INSTANCE;

    public enum Brightness { SCREEN, GAMMA, SKY, POTION, NONE }

    public enum Weather {
        CLEAR(Biome.Precipitation.NONE), SNOW(Biome.Precipitation.SNOW), RAIN(Biome.Precipitation.RAIN), DUSTY(Biome.Precipitation.NONE);

        private final Biome.Precipitation precipitation;

        Weather(Biome.Precipitation precipitation) { this.precipitation = precipitation; }
    }

    /** Night vision we added (vanilla never gives this amplifier). */
    private static final int OWN_AMPLIFIER = 68;

    private final Setting<Brightness> brightness = mode("Brightness", Brightness.GAMMA);
    private final Setting<Color> color = color("Color", 255, 255, 255, 40);
    private final Setting<Integer> lightLevel = num("LightLevel", 15, 0, 15);
    private final Setting<Boolean> worldTime = bool("WorldTime", false).setPage("Time");
    private final Setting<Boolean> sync = bool("Sync", false).setPage("Time");
    private final Setting<Float> time = num("Time", 6.0f, 0.0f, 24.0f).setPage("Time");
    private final Setting<Boolean> worldWeather = bool("WorldWeather", false).setPage("Weather");
    private final Setting<Weather> weather = mode("Weather", Weather.CLEAR).setPage("Weather");
    private final Setting<Boolean> force = bool("Force", false).setPage("Weather");
    private final Setting<Float> amount = num("Amount", 1.0f, 0.0f, 1.0f).setPage("Weather");

    private double savedGamma;
    private Brightness lastMode;

    public AmbienceModule() {
        super("Ambience", "Changes several ambient things.", Category.RENDER);
        INSTANCE = this;
        color.setVisibility(v -> brightness.getValue() == Brightness.SCREEN);
        lightLevel.setVisibility(v -> brightness.getValue() == Brightness.SKY);
        time.setVisibility(v -> !sync.getValue());
    }

    public static boolean on() {
        return INSTANCE != null && INSTANCE.isEnabled();
    }

    @Override
    public void onEnable() {
        savedGamma = mc.options.getGamma().getValue();
        lastMode = null;
    }

    @Override
    public void onDisable() {
        restore();
    }

    @Subscribe
    private void onTick(TickEvent event) {
        if (nullCheck()) return;
        if (lastMode != brightness.getValue()) {
            restore();
            lastMode = brightness.getValue();
        }
        if (brightness.getValue() == Brightness.GAMMA) {
            ((SimpleOptionAccessor) (Object) mc.options.getGamma()).phantom$setValue(1000.0);
        } else if (brightness.getValue() == Brightness.POTION && !mc.player.hasStatusEffect(StatusEffects.NIGHT_VISION)) {
            mc.player.addStatusEffect(new StatusEffectInstance(StatusEffects.NIGHT_VISION, -1, OWN_AMPLIFIER));
        }
        if (worldTime.getValue()) mc.world.getLevelProperties().setTimeOfDay(timeOfDay());
        if (worldWeather.getValue()) {
            float strength = weather.getValue() == Weather.RAIN || weather.getValue() == Weather.SNOW ? amount.getValue() : 0.0F;
            mc.world.setRainGradient(strength);
        }
    }

    @Override
    public void onRender2D(Render2DEvent event) {
        if (brightness.getValue() == Brightness.SCREEN && color.getValue().getAlpha() > 0) {
            event.getContext().fill(0, 0, event.getContext().getScaledWindowWidth(), event.getContext().getScaledWindowHeight(), color.getValue().getRGB());
        }
    }

    /** Sky light factor for the lightmap, or -1 to keep vanilla's (MixinLightmapTextureManager). */
    public float skyLight() {
        return brightness.getValue() == Brightness.SKY ? lightLevel.getValue() / 15.0F : -1.0F;
    }

    /** Precipitation forced on every biome, or null (MixinBiome). */
    public Biome.Precipitation forcedPrecipitation() {
        return worldWeather.getValue() && force.getValue() ? weather.getValue().precipitation : null;
    }

    private long timeOfDay() {
        float hours;
        if (sync.getValue()) {
            Calendar calendar = Calendar.getInstance();
            hours = calendar.get(Calendar.HOUR_OF_DAY) + calendar.get(Calendar.MINUTE) / 60.0F;
        } else {
            hours = time.getValue();
        }
        return (long) (hours * 1000.0F + 18000.0F); // 0 h is midnight (18000 ticks)
    }

    private void restore() {
        if (mc.player != null) {
            StatusEffectInstance effect = mc.player.getStatusEffect(StatusEffects.NIGHT_VISION);
            if (effect != null && effect.getAmplifier() == OWN_AMPLIFIER) mc.player.removeStatusEffect(StatusEffects.NIGHT_VISION);
        }
        ((SimpleOptionAccessor) (Object) mc.options.getGamma()).phantom$setValue(savedGamma);
    }
}
