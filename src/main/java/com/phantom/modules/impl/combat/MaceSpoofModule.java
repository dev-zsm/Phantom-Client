package com.phantom.modules.impl.combat;

import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import com.phantom.Phantom;
import com.phantom.api.AutoCrystalApi;
import com.phantom.event.impl.entity.player.PreTickEvent;
import com.phantom.event.impl.render.Render3DEvent;
import com.phantom.event.system.Subscribe;
import com.phantom.modules.Module;
import com.phantom.modules.impl.client.TargetsModule;
import com.phantom.settings.Setting;
import com.phantom.util.MaceUtil;
import com.phantom.util.inventory.Result;
import com.phantom.util.render.RenderUtil;

/**
 * Port of keskinsware/Nami's MaceSpoof (itself a port of Tidal's).
 * Attacks the closest target with a mace, but only while falling far enough for the
 * smash bonus to reach MinDamage.
 *
 * Defaults are tuned for Grim (2b2t):
 *   - Range 3.0 is the vanilla survival entity reach Grim enforces.
 *   - Grim's reach check raycasts the server-side look vector, so Rotate silently aims at
 *     the closest point of the hitbox right before the attack packet.
 *   - Never attacks while using an item: that flags MultiActions.
 *   - HitDelay off: the smash bonus is not scaled by attack cooldown, so a missed window
 *     costs far more than a partly charged hit.
 *   - WaitForMax only holds the hit while the next tick is clearly still in reach, since
 *     one smash resets server fall distance and the bonus grows with every block fallen.
 */
public class MaceSpoofModule extends Module {
   public static final String ID = "MaceSpoof";
   private static final int ROT_PRIORITY = 95;

   private final Setting<Double> range = this.num("Range", Double.valueOf(3.0), Double.valueOf(0.5), Double.valueOf(6.0));
   private final Setting<Double> minDamage = this.num("MinDamage", Double.valueOf(4.0), Double.valueOf(1.0), Double.valueOf(36.0));
   private final Setting<Boolean> waitForMax = this.bool("WaitForMax", true);
   private final Setting<Boolean> hitDelay = this.bool("HitDelay", false);
   private final Setting<MaceUtil.Swap> swap = this.mode("Swap", MaceUtil.Swap.SILENT);
   private final Setting<Boolean> rotate = this.bool("Rotate", true);
   private final Setting<Boolean> swing = this.bool("Swing", true);
   private final Setting<Boolean> render = this.bool("Render", true);

   private final MaceUtil.FallTracker fall = new MaceUtil.FallTracker();
   private Entity currentTarget;
   private String info;

   public MaceSpoofModule() {
      super("MaceSpoof", "Attacks with a mace during a good fall-damage window.", Module.Category.COMBAT);
   }

   @Override
   public void onEnable() {
      this.fall.reset();
      this.currentTarget = null;
      this.info = null;
   }

   @Override
   public void onDisable() {
      this.fall.reset();
      this.currentTarget = null;
      this.info = null;
      Phantom.ROTATION_MANAGER.cancel(ID);
   }

   @Subscribe
   private void onPreTick(PreTickEvent event) {
      if (nullCheck() || mc.interactionManager == null || mc.player.isDead() || mc.player.isSpectator() || mc.currentScreen instanceof HandledScreen) {
         return;
      }

      this.info = null;
      this.fall.tick();
      this.currentTarget = null;

      // AutoMace runs its own smash timing; two modules hitting the same fall wastes the second
      AutoMaceModule autoMace = Phantom.MODULE_MANAGER.getModuleByClass(AutoMaceModule.class);
      if (autoMace != null && autoMace.isEnabled()) {
         return;
      }

      if (this.fall.get() <= MaceUtil.SMASH_FALL) {
         return;
      }

      // let the crystal aura work first when it is actually doing damage
      AutoCrystalApi ac = Phantom.MODULE_MANAGER.getModuleByInterface(AutoCrystalApi.class);
      if (ac != null && ac.isEnabled() && ac.getLastBestDamage() > 0.0F) {
         return;
      }

      if (mc.player.isUsingItem()) {
         return;
      }

      Result mace = MaceUtil.findMace(this.swap.getValue());
      if (mace == null) {
         return;
      }

      float damage = MaceUtil.smashDamage(this.fall.get(), mace.stack());
      if (damage < this.minDamage.getValue()) {
         return;
      }

      Entity target = this.findTarget();
      if (target == null) {
         return;
      }

      this.currentTarget = target;
      this.info = String.format("%.1f", damage);

      if (this.hitDelay.getValue() && mc.player.getAttackCooldownProgress(0.0F) < 1.0F) {
         return;
      }

      if (this.waitForMax.getValue() && !MaceUtil.lastChance(target, this.range.getValue())) {
         return;
      }

      if (MaceUtil.strike(ID, ROT_PRIORITY, target, mace, this.swap.getValue(), this.rotate.getValue(), this.swing.getValue(), this.range.getValue(), false)) {
         // the smash resets the server's fall distance, so start counting again
         this.fall.reset();
         this.info = null;
      }
   }

   private Entity findTarget() {
      TargetsModule targets = Phantom.MODULE_MANAGER.getModuleByClass(TargetsModule.class);
      if (targets == null) {
         return null;
      }

      Vec3d eye = mc.player.getCameraPosVec(1.0F);
      Entity best = null;
      double bestDist = this.range.getValue();

      for (Entity e : mc.world.getEntities()) {
         if (e == mc.player || !e.isAlive() || !targets.isValidTarget(e)) {
            continue;
         }

         double d = MaceUtil.reach(eye, e.getBoundingBox());
         if (d <= bestDist) {
            bestDist = d;
            best = e;
         }
      }

      return best;
   }

   @Override
   public void onRender3D(Render3DEvent event) {
      Entity e = this.currentTarget;
      if (this.render.getValue() && e != null && !nullCheck()) {
         float pt = event.getDelta();
         double ix = e.lastRenderX + (e.getX() - e.lastRenderX) * (double)pt;
         double iy = e.lastRenderY + (e.getY() - e.lastRenderY) * (double)pt;
         double iz = e.lastRenderZ + (e.getZ() - e.lastRenderZ) * (double)pt;
         Box box = e.getBoundingBox().offset(ix - e.getX(), iy - e.getY(), iz - e.getZ());
         RenderUtil.drawBox(event.getMatrix(), box, Phantom.COLOR_MANAGER.get("ui"), 1.5F);
      }
   }

   @Override
   public String getDisplayInfo() {
      return this.info;
   }
}
