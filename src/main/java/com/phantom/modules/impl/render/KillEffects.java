package com.phantom.modules.impl.render;

import com.phantom.event.impl.network.PacketEvent;
import com.phantom.event.impl.render.Render3DEvent;
import com.phantom.event.system.Subscribe;
import com.phantom.modules.Module;
import com.phantom.modules.impl.client.ClickGuiModule;
import com.phantom.settings.ColorSetting;
import com.phantom.settings.Setting;
import com.phantom.util.render.RenderUtil;
import net.minecraft.client.particle.FireworksSparkParticle;
import net.minecraft.client.particle.Particle;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LightningEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.network.packet.s2c.play.EntityDamageS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityStatusS2CPacket;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.awt.Color;
import java.util.Iterator;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;

/** KillEffects (Hachimi): lightning, a firework burst and a "hive" where a player dies. */
public class KillEffects extends Module {
    private static final long ATTACK_MEMORY_MS = 5000L;
    private static final byte DEATH_STATUS = 3;

    private final Setting<Boolean> ignoreSelf = bool("IgnoreSelf", "Dont adds effects when you die", true);
    private final Setting<Boolean> onlyAttacked = bool("OnlyAttacked", "Only adds effects to attacked player's death", true);
    private final Setting<Boolean> firework = bool("Firework", "Explodes a firework at the player's death", true);
    private final Setting<Boolean> lightning = bool("Lightning", "Summon lightning at the player's death", true);
    private final Setting<Integer> strikes = num("Strikes", "The number of lightning strikes", 1, 1, 5);
    private final Setting<Boolean> hive = bool("Hive", "Hexagon hive rising where the player died", true);
    private final Setting<Color> hiveColor = ((ColorSetting) color("HiveColor", "The hive color", Color.WHITE)).synced();
    private final Setting<Float> hiveDuration = num("HiveDuration", "The duration of the hive", 0.7F, 0.1F, 1.0F);

    /** Entity id -> when you last hit it. */
    private final Map<Integer, Long> attacked = new ConcurrentHashMap<>();
    private final ConcurrentLinkedQueue<Hive> hives = new ConcurrentLinkedQueue<>();
    private final Random random = new Random();
    private int fakeId = -1_000_000;

    public KillEffects() {
        super("KillEffects", "Adds effects to player deaths", Category.RENDER);
        strikes.setVisibility(v -> lightning.getValue());
        hiveColor.setVisibility(v -> hive.getValue());
        hiveDuration.setVisibility(v -> hive.getValue());
    }

    @Override
    public void onDisable() {
        attacked.clear();
        hives.clear();
    }

    @Subscribe
    private void onPacket(PacketEvent.Receive event) {
        if (mc.world == null || mc.player == null) return;
        if (event.getPacket() instanceof EntityDamageS2CPacket packet && packet.sourceCauseId() == mc.player.getId()) {
            long now = System.currentTimeMillis();
            attacked.entrySet().removeIf(e -> now - e.getValue() > ATTACK_MEMORY_MS);
            attacked.put(packet.entityId(), now);
        } else if (event.getPacket() instanceof EntityStatusS2CPacket packet && packet.getStatus() == DEATH_STATUS) {
            mc.execute(() -> {
                if (mc.world == null) return;
                Entity entity = packet.getEntity(mc.world);
                if (entity instanceof PlayerEntity player) onDeath(player);
            });
        }
    }

    private void onDeath(PlayerEntity player) {
        if (ignoreSelf.getValue() && player == mc.player) return;
        if (onlyAttacked.getValue() && !wasAttacked(player)) return;
        Vec3d pos = player.getEntityPos();
        if (lightning.getValue()) {
            for (int i = 0; i < strikes.getValue(); i++) {
                LightningEntity bolt = new LightningEntity(EntityType.LIGHTNING_BOLT, mc.world);
                bolt.setPosition(pos.x, pos.y, pos.z);
                bolt.setId(fakeId--);
                mc.world.addEntity(bolt);
            }
        }
        if (firework.getValue()) burst(pos.x, pos.y, pos.z);
        if (hive.getValue()) {
            hives.add(new Hive(pos, hiveColor.getValue(), (long) (1000.0F * hiveDuration.getValue()), System.currentTimeMillis()));
        }
    }

    private boolean wasAttacked(Entity entity) {
        Long time = attacked.get(entity.getId());
        return time != null && System.currentTimeMillis() - time < ATTACK_MEMORY_MS;
    }

    /** The vanilla large-ball firework shape, in the client color. */
    private void burst(double x, double y, double z) {
        int rgb = clientColor().getRGB() & 0xFFFFFF;
        for (int i = -4; i <= 4; i++) {
            for (int j = -4; j <= 4; j++) {
                for (int k = -4; k <= 4; k++) {
                    double dx = j + (random.nextDouble() - random.nextDouble()) * 0.5;
                    double dy = i + (random.nextDouble() - random.nextDouble()) * 0.5;
                    double dz = k + (random.nextDouble() - random.nextDouble()) * 0.5;
                    double len = Math.sqrt(dx * dx + dy * dy + dz * dz) / 0.5 + random.nextGaussian() * 0.05;
                    spark(x, y, z, dx / len, dy / len, dz / len, rgb);
                    if (i != -4 && i != 4 && j != -4 && j != 4) k += 7;
                }
            }
        }
    }

    private void spark(double x, double y, double z, double vx, double vy, double vz, int rgb) {
        if (mc.particleManager == null || mc.world == null) return;
        Particle particle = mc.particleManager.addParticle(ParticleTypes.FIREWORK, x, y, z, vx, vy, vz);
        if (particle instanceof FireworksSparkParticle.Explosion spark) {
            spark.setTrail(false);
            spark.setFlicker(false);
            spark.setColor(rgb);
        }
    }

    private static Color clientColor() {
        ClickGuiModule gui = ClickGuiModule.getInstance();
        return gui != null ? gui.getBaseColor() : new Color(130, 60, 220);
    }

    @Override
    public void onRender3D(Render3DEvent event) {
        if (!hive.getValue()) return;
        long now = System.currentTimeMillis();
        for (Iterator<Hive> it = hives.iterator(); it.hasNext(); ) {
            Hive h = it.next();
            float t = (now - h.start) / (float) h.duration;
            if (t >= 1.0F) {
                it.remove();
                continue;
            }
            h.render(t);
        }
    }

    /** Rings of hexagon cells growing out of the death spot and rising while they fade. */
    private record Hive(Vec3d pos, Color color, long duration, long start) {
        private static final double CELL = 0.35;

        void render(float t) {
            float ease = Easing.OUT_CUBIC.apply(t);
            int alpha = (int) (color.getAlpha() * (1.0F - t));
            Color line = RenderUtil.withAlpha(color, alpha);
            Color fill = RenderUtil.withAlpha(color, alpha / 5);
            double y = pos.y + ease * 1.6;
            double spread = 0.4 + ease * 1.2;
            hexagon(pos.x, y, pos.z, CELL * (0.6 + ease), line, fill);
            for (int i = 0; i < 6; i++) {
                double angle = Math.PI / 3.0 * i + Math.PI / 6.0;
                double cx = pos.x + Math.cos(angle) * spread;
                double cz = pos.z + Math.sin(angle) * spread;
                hexagon(cx, y - ease * 0.3, cz, CELL * (0.4 + ease * 0.6), line, fill);
            }
        }

        private static void hexagon(double x, double y, double z, double radius, Color line, Color fill) {
            Vec3d[] points = new Vec3d[6];
            for (int i = 0; i < 6; i++) {
                double a = Math.PI / 3.0 * i;
                points[i] = new Vec3d(x + Math.cos(a) * radius, y, z + Math.sin(a) * radius);
            }
            for (int i = 0; i < 6; i++) RenderUtil.drawLine(points[i], points[(i + 1) % 6], line, 1.5F, true);
            double h = radius * 0.8;
            RenderUtil.drawBoxFilled(new Box(x - h * 0.5, y - 0.01, z - h * 0.5, x + h * 0.5, y + 0.01, z + h * 0.5), fill, true);
        }
    }
}
