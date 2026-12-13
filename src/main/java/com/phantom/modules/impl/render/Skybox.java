package com.phantom.modules.impl.render;

import com.phantom.event.impl.entity.player.TickEvent;
import com.phantom.event.impl.network.PacketEvent;
import com.phantom.event.system.Subscribe;
import com.phantom.modules.Module;
import com.phantom.settings.ColorSetting;
import com.phantom.settings.Setting;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.network.packet.s2c.play.GameStateChangeS2CPacket;
import net.minecraft.network.packet.s2c.play.WorldTimeUpdateS2CPacket;
import org.joml.Vector4f;

import java.awt.Color;

/**
 * Skybox (Hachimi): forces the weather (clear / rain / thunder / ash) and the time of day, and recolors the sky,
 * the clouds and the fog (with its own start / end distance). Server weather and time packets are swallowed while
 * it overrides them; the real weather comes back when it is turned off.
 */
public class Skybox extends Module {
    public static Skybox INSTANCE;

    public enum Weather { Clear, Rain, Thunder, Ash, Vanilla }

    private final Setting<Weather> weather = mode("Weather", "The world weather", Weather.Clear);
    private final Setting<Boolean> worldTime = bool("WorldTime", "Custom the world time", false);
    private final Setting<Integer> time = num("Time", "The world time of day", 6000, 0, 24000);
    private final Setting<Boolean> sky = bool("Sky", "Changes the world skybox color", true);
    private final Setting<Color> skyColor = color("SkyColor", "The color for the world skybox", new Color(255, 0, 0));
    private final Setting<Boolean> cloud = bool("Cloud", "Changes the world cloud color", false);
    private final Setting<Color> cloudColor = color("CloudColor", "The color for the world clouds", new Color(255, 0, 0));
    private final Setting<Boolean> fog = bool("Fog", "Changes the world fog color", false);
    private final Setting<Float> fogStart = num("FogStart", "The fog start distance", 0.0F, 0.0F, 256.0F);
    private final Setting<Float> fogEnd = num("FogEnd", "The fog end distance", 64.0F, 10.0F, 256.0F);
    private final Setting<Color> fogColor = ((ColorSetting) color("FogColor", "The color for the world fog", new Color(255, 0, 0))).synced();

    /** The weather the server really has, put back on disable. */
    private Weather serverWeather;

    public Skybox() {
        super("Skybox", "Changes the rendering of the world skybox", Category.RENDER);
        INSTANCE = this;
        time.setVisibility(v -> worldTime.getValue());
        skyColor.setVisibility(v -> sky.getValue());
        cloudColor.setVisibility(v -> cloud.getValue());
        fogStart.setVisibility(v -> fog.getValue());
        fogEnd.setVisibility(v -> fog.getValue());
        fogColor.setVisibility(v -> fog.getValue());
    }

    @Override
    public void onEnable() {
        ClientWorld world = mc.world;
        if (world == null) return;
        serverWeather = world.isThundering() ? Weather.Thunder : world.isRaining() ? Weather.Rain : Weather.Clear;
        apply(weather.getValue());
    }

    @Override
    public void onDisable() {
        if (mc.world != null && serverWeather != null) apply(serverWeather);
    }

    @Override
    public String getDisplayInfo() {
        return weather.getValue().name();
    }

    @Subscribe
    private void onTick(TickEvent event) {
        if (mc.world == null) return;
        apply(weather.getValue());
        if (worldTime.getValue()) mc.world.getLevelProperties().setTimeOfDay(time.getValue());
    }

    @Subscribe
    private void onPacket(PacketEvent.Receive event) {
        if (event.getPacket() instanceof WorldTimeUpdateS2CPacket && worldTime.getValue()) {
            event.cancel();
            return;
        }
        if (event.getPacket() instanceof GameStateChangeS2CPacket packet && weather.getValue() != Weather.Vanilla) {
            GameStateChangeS2CPacket.Reason reason = packet.getReason();
            if (reason == GameStateChangeS2CPacket.RAIN_STARTED || reason == GameStateChangeS2CPacket.RAIN_GRADIENT_CHANGED) {
                serverWeather = Weather.Rain;
                event.cancel();
            } else if (reason == GameStateChangeS2CPacket.RAIN_STOPPED) {
                serverWeather = Weather.Clear;
                event.cancel();
            } else if (reason == GameStateChangeS2CPacket.THUNDER_GRADIENT_CHANGED) {
                serverWeather = Weather.Thunder;
                event.cancel();
            }
        }
    }

    private void apply(Weather w) {
        ClientWorld world = mc.world;
        switch (w) {
            case Clear, Ash -> {
                world.getLevelProperties().setRaining(false);
                world.setRainGradient(0.0F);
                world.setThunderGradient(0.0F);
            }
            case Rain -> {
                world.getLevelProperties().setRaining(true);
                world.setRainGradient(1.0F);
                world.setThunderGradient(0.0F);
            }
            case Thunder -> {
                world.getLevelProperties().setRaining(true);
                world.setRainGradient(1.0F);
                world.setThunderGradient(1.0F);
            }
            case Vanilla -> {
            }
        }
    }

    // ------------------------------------------------------------------ read by the render mixins
    private static boolean on() {
        return INSTANCE != null && INSTANCE.isEnabled() && mc.world != null;
    }

    /** ARGB sky color, or null to keep vanilla. */
    public static Integer skyColor() {
        return on() && INSTANCE.sky.getValue() ? INSTANCE.skyColor.getValue().getRGB() | 0xFF000000 : null;
    }

    /** ARGB cloud color, or null to keep vanilla. */
    public static Integer cloudColor() {
        if (!on() || !INSTANCE.cloud.getValue()) return null;
        Color c = INSTANCE.cloudColor.getValue();
        return (0xCC << 24) | (c.getRGB() & 0xFFFFFF);
    }

    /** Fog color, or null to keep vanilla. */
    public static Vector4f fogColor() {
        if (!on() || !INSTANCE.fog.getValue()) return null;
        Color c = INSTANCE.fogColor.getValue();
        return new Vector4f(c.getRed() / 255.0F, c.getGreen() / 255.0F, c.getBlue() / 255.0F, 1.0F);
    }

    /** {start, end} of the fog, or null to keep vanilla. */
    public static float[] fogRange() {
        if (!on() || !INSTANCE.fog.getValue()) return null;
        float start = INSTANCE.fogStart.getValue();
        return new float[]{start, Math.max(start + 1.0F, INSTANCE.fogEnd.getValue())};
    }

    /** White ash falls (the "Ash" weather). */
    public static boolean ash() {
        return on() && INSTANCE.weather.getValue() == Weather.Ash;
    }
}
