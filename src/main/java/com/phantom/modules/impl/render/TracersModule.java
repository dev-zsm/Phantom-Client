package com.phantom.modules.impl.render;

import com.phantom.Phantom;
import com.phantom.event.impl.render.Render3DEvent;
import com.phantom.modules.Module;
import com.phantom.settings.Setting;
import com.phantom.util.render.RenderUtil;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.awt.Color;

/** Tracers (Mio): lines from your crosshair to the players nearby. */
public class TracersModule extends Module {
    public enum Hitbox {
        HEAD(0.85f), BODY(0.5f), LEGS(0.0f);

        private final float height;

        Hitbox(float height) { this.height = height; }
    }

    private static final EquipmentSlot[] ARMOR = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};

    private final Setting<Hitbox> hitbox = mode("Hitbox", Hitbox.BODY);
    private final Setting<Float> maxDistance = num("MaxDistance", 256.0f, 8.0f, 512.0f);
    private final Setting<Float> lineWidth = num("LineWidth", 1.5f, 0.5f, 5.0f);
    private final Setting<Color> color = color("Color", 255, 255, 255, 200);
    private final Setting<Boolean> stem = bool("Stem", false);
    private final Setting<Boolean> distanceColor = bool("DistanceColor", true);
    private final Setting<Color> friendColor = color("FriendColor", 85, 255, 255, 255);
    private final Setting<Boolean> ignoreFriends = bool("IgnoreFriends", false);
    private final Setting<Boolean> ignoreNakeds = bool("IgnoreNakeds", false);

    public TracersModule() {
        super("Tracers", "Draws lines from your crosshair to the players nearby.", Category.RENDER);
    }

    @Override
    public void onRender3D(Render3DEvent event) {
        Vec3d origin = RenderUtil.tracerOrigin();
        Vec3d cam = mc.gameRenderer.getCamera().getCameraPos();
        for (PlayerEntity player : mc.world.getPlayers()) {
            if (player == mc.player || cam.distanceTo(player.getEntityPos()) > maxDistance.getValue()) continue;
            boolean friend = Phantom.FRIEND_MANAGER.isFriend(player);
            if (friend && ignoreFriends.getValue()) continue;
            if (ignoreNakeds.getValue() && isNaked(player)) continue;

            Vec3d feet = player.getLerpedPos(event.getDelta());
            Vec3d target = feet.add(0.0, player.getHeight() * hitbox.getValue().height, 0.0);
            Color c = color.getValue();
            if (distanceColor.getValue()) {
                float t = 1.0F - (float) ((MathHelper.clamp(mc.player.getEyePos().distanceTo(target), 8.0, 64.0) - 8.0) / 56.0);
                c = RenderUtil.withAlpha(RenderUtil.blend(Color.RED, Color.GREEN, t), color.getValue().getAlpha());
            }
            if (friend) c = RenderUtil.withAlpha(friendColor.getValue(), color.getValue().getAlpha());

            RenderUtil.drawLine(origin, target, c, lineWidth.getValue());
            if (stem.getValue()) RenderUtil.drawLine(feet, feet.add(0.0, player.getStandingEyeHeight(), 0.0), c, lineWidth.getValue());
        }
    }

    private static boolean isNaked(PlayerEntity player) {
        for (EquipmentSlot slot : ARMOR) if (!player.getEquippedStack(slot).isEmpty()) return false;
        return true;
    }
}
