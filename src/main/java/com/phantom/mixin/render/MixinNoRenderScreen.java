package com.phantom.mixin.render;

import com.phantom.modules.impl.render.NoRenderModule;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.hud.BossBarHud;
import net.minecraft.client.gui.hud.InGameOverlayRenderer;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.item.HeldItemRenderer;
import net.minecraft.client.texture.Sprite;
import net.minecraft.client.toast.SystemToast;
import net.minecraft.client.toast.Toast;
import net.minecraft.client.toast.ToastManager;
import net.minecraft.client.toast.TutorialToast;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** NoRender, everything drawn on your own screen: hurt cam, totem animation, hands, fire / water overlays, boss bars, toasts. */
@Mixin(GameRenderer.class)
public class MixinNoRenderScreen {
    @Inject(method = "tiltViewWhenHurt", at = @At("HEAD"), cancellable = true)
    private void phantom$noHurtCam(MatrixStack matrices, float tickProgress, CallbackInfo ci) {
        if (NoRenderModule.on() && NoRenderModule.INSTANCE.hurtCam()) ci.cancel();
    }

    @Inject(method = "showFloatingItem", at = @At("HEAD"), cancellable = true)
    private void phantom$noTotemOverlay(ItemStack floatingItem, CallbackInfo ci) {
        if (NoRenderModule.on() && NoRenderModule.INSTANCE.totemOverlay() && floatingItem.isOf(Items.TOTEM_OF_UNDYING)) ci.cancel();
    }

    @Mixin(HeldItemRenderer.class)
    public static class Hands {
        @Inject(method = "renderItem(FLnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/command/OrderedRenderCommandQueue;Lnet/minecraft/client/network/ClientPlayerEntity;I)V",
                at = @At("HEAD"), cancellable = true)
        private void phantom$noHands(CallbackInfo ci) {
            if (NoRenderModule.on() && NoRenderModule.INSTANCE.hands()) ci.cancel();
        }
    }

    @Mixin(InGameOverlayRenderer.class)
    public static class Overlays {
        @Inject(method = "renderFireOverlay", at = @At("HEAD"), cancellable = true)
        private static void phantom$noFire(MatrixStack matrices, VertexConsumerProvider vertexConsumers, Sprite sprite, CallbackInfo ci) {
            if (NoRenderModule.on() && NoRenderModule.INSTANCE.fire()) ci.cancel();
        }

        @Inject(method = "renderUnderwaterOverlay", at = @At("HEAD"), cancellable = true)
        private static void phantom$noTint(MinecraftClient client, MatrixStack matrices, VertexConsumerProvider vertexConsumers, CallbackInfo ci) {
            if (NoRenderModule.on() && NoRenderModule.INSTANCE.tint()) ci.cancel();
        }
    }

    @Mixin(BossBarHud.class)
    public static class BossBars {
        @Inject(method = "render", at = @At("HEAD"), cancellable = true)
        private void phantom$noBossBars(DrawContext context, CallbackInfo ci) {
            if (NoRenderModule.on() && NoRenderModule.INSTANCE.bossBars()) ci.cancel();
        }
    }

    @Mixin(ToastManager.class)
    public static class Toasts {
        @Inject(method = "add", at = @At("HEAD"), cancellable = true)
        private void phantom$filterToast(Toast toast, CallbackInfo ci) {
            if (!NoRenderModule.on()) return;
            if (toast instanceof TutorialToast && NoRenderModule.INSTANCE.tutorialToast()) ci.cancel();
            else if (toast instanceof SystemToast system && system.getType() == SystemToast.Type.UNSECURE_SERVER_WARNING && NoRenderModule.INSTANCE.unsecureServer()) ci.cancel();
        }
    }
}
