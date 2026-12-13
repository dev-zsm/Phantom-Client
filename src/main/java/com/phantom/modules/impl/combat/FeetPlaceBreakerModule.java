package com.phantom.modules.impl.combat;

import com.phantom.settings.Setting;
import net.minecraft.block.BlockState;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.block.Blocks;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Items;
import net.minecraft.network.packet.s2c.play.BlockUpdateS2CPacket;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import com.phantom.Phantom;
import com.phantom.event.impl.entity.player.PreTickEvent;
import com.phantom.event.impl.network.PacketEvent;
import com.phantom.event.system.Subscribe;
import com.phantom.modules.Module;
import com.phantom.modules.impl.world.SpeedMineModule;
import com.phantom.util.PlaceUtil;
import com.phantom.util.inventory.InventoryUtil;
import com.phantom.util.inventory.Result;

/**
 * Repeats the feet-place sequence using server-confirmed block states:
 * mine feet block -> place glass -> mine glass -> crystal while the cell is
 * open -> mine a newly placed obsidian block and repeat.
 */
public final class FeetPlaceBreakerModule extends Module {
   private static final Direction[] HORIZONTAL = {
      Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST
   };
   private static final double MINE_PRIORITY = 25.0;
   private static final long PLACE_RETRY_MS = 250L;

   private final Setting<Boolean> pauseEat = this.bool("PauseEat", true);

   private final SpeedMineModule.MineFinishListener finishListener = this::onMineFinish;
   private BlockPos activePos;
   private PlayerEntity target;
   private Phase phase = Phase.IDLE;
   private long lastPlaceAttempt;

   public FeetPlaceBreakerModule() {
      super("FeetPlaceBreaker", "Cycles feet-place mining, glass blocking and AutoCrystal pressure.", Module.Category.COMBAT);
   }

   @Override
   public void onEnable() {
      reset();
      SpeedMineModule mine = Phantom.MODULE_MANAGER.getModuleByClass(SpeedMineModule.class);
      if (mine != null) mine.addFinishListener(this.finishListener);
   }

   @Override
   public void onDisable() {
      SpeedMineModule mine = Phantom.MODULE_MANAGER.getModuleByClass(SpeedMineModule.class);
      if (mine != null) mine.removeFinishListener(this.finishListener);
      reset();
   }

   private void reset() {
      activePos = null;
      target = null;
      phase = Phase.IDLE;
      lastPlaceAttempt = 0L;
   }

   private void onMineFinish(BlockPos pos) {
      if (nullCheck()) return;
      if (activePos != null && !activePos.equals(pos)) return;

      AutoMineModule autoMine = Phantom.MODULE_MANAGER.getModuleByClass(AutoMineModule.class);
      PlayerEntity currentTarget = autoMine != null ? autoMine.getTargetPlayer() : null;
      if (!validTarget(currentTarget) || !isFeetSide(currentTarget, pos)) return;

      if (activePos == null) {
         activePos = pos.toImmutable();
         target = currentTarget;
      }

      if (phase == Phase.IDLE || phase == Phase.MINING_OBSIDIAN || phase == Phase.MINING_GLASS) {
         if (mc.world.getBlockState(activePos).isAir()) {
            phase = phase == Phase.MINING_GLASS ? Phase.CRYSTAL : Phase.GLASS_PENDING;
         }
      }
   }

   @Subscribe
   private void onPacket(PacketEvent.Receive event) {
      if (activePos == null || !(event.getPacket() instanceof BlockUpdateS2CPacket packet)) return;
      if (!packet.getPos().equals(activePos)) return;

      BlockState state = packet.getState();
      if (state.isOf(Blocks.GLASS) && phase == Phase.GLASS_PENDING) {
         phase = Phase.MINING_GLASS;
      } else if (state.isAir()) {
         if (phase == Phase.IDLE) phase = Phase.GLASS_PENDING;
         else if (phase == Phase.MINING_GLASS) phase = Phase.CRYSTAL;
         else if (phase == Phase.MINING_OBSIDIAN) phase = Phase.GLASS_PENDING;
      } else if (isObsidian(state) && phase == Phase.CRYSTAL) {
         phase = Phase.MINING_OBSIDIAN;
      }
   }

   /** PauseEat: eating / drinking (main hand or offhand gap) holds the whole cycle; it resumes where it was. */
   private boolean isEating() {
      if (!pauseEat.getValue()) return false;
      if (mc.player.isUsingItem() && mc.player.getActiveItem().contains(DataComponentTypes.CONSUMABLE)) return true;
      OffhandModule offhand = Phantom.MODULE_MANAGER.getModuleByClass(OffhandModule.class);
      return offhand != null && offhand.shouldDeferForEat();
   }

   @Subscribe
   private void onPreTick(PreTickEvent event) {
      if (nullCheck() || isEating()) return;

      AutoMineModule autoMine = Phantom.MODULE_MANAGER.getModuleByClass(AutoMineModule.class);
      SpeedMineModule speedMine = Phantom.MODULE_MANAGER.getModuleByClass(SpeedMineModule.class);
      AutoCrystalModule crystal = Phantom.MODULE_MANAGER.getModuleByClass(AutoCrystalModule.class);
      if (autoMine == null || !autoMine.isEnabled() || speedMine == null || !speedMine.isEnabled()) return;
      speedMine.addFinishListener(this.finishListener);

      PlayerEntity currentTarget = autoMine.getTargetPlayer();
      if (!validTarget(currentTarget)) return;

      if (activePos == null) return; // AutoMine's first completed feet-block mine selects the cycle position.
      if (target != currentTarget && !isFeetSide(currentTarget, activePos)) {
         reset();
         return;
      }
      target = currentTarget;

      BlockState state = mc.world.getBlockState(activePos);
      if (phase == Phase.IDLE && state.isAir()) phase = Phase.GLASS_PENDING;
      if (phase == Phase.GLASS_PENDING) {
         if (state.isOf(Blocks.GLASS)) {
            phase = Phase.MINING_GLASS;
         } else if (state.isAir()) {
            placeGlass();
         } else if (isObsidian(state)) {
            phase = Phase.MINING_OBSIDIAN;
         }
      }

      if (phase == Phase.MINING_GLASS) {
         if (state.isAir()) {
            phase = Phase.CRYSTAL;
         } else if (state.isOf(Blocks.GLASS) && !speedMine.alreadyBreaking(activePos)) {
            speedMine.silentBreakBlock(activePos, MINE_PRIORITY);
         }
      }

      if (phase == Phase.CRYSTAL) {
         if (isObsidian(state)) {
            phase = Phase.MINING_OBSIDIAN;
         } else if (state.isAir() && crystal != null && crystal.isEnabled()) {
            BlockState base = mc.world.getBlockState(activePos.down());
            if (base.isOf(Blocks.OBSIDIAN) || base.isOf(Blocks.BEDROCK)) {
               crystal.preplaceCrystal(activePos, true);
            }
         }
      }

      if (phase == Phase.MINING_OBSIDIAN) {
         if (state.isAir()) {
            phase = Phase.GLASS_PENDING;
         } else if (isObsidian(state) && !speedMine.alreadyBreaking(activePos)) {
            speedMine.silentBreakBlock(activePos, MINE_PRIORITY);
         }
      }
   }

   private void placeGlass() {
      long now = System.currentTimeMillis();
      if (now - lastPlaceAttempt < PLACE_RETRY_MS || !PlaceUtil.canPlace(activePos)) return;
      Result glass = InventoryUtil.find(Items.GLASS, InventoryUtil.PLACE_SCOPE);
      if (!glass.found()) return;
      lastPlaceAttempt = now;
      if (Phantom.PLACEMENT_MANAGER.enqueue(activePos, glass.slot())) {
         Phantom.PLACEMENT_MANAGER.flushQueue();
      }
   }

   private boolean validTarget(PlayerEntity player) {
      return player != null && player.isAlive() && !player.isRemoved();
   }

   private boolean isFeetSide(PlayerEntity player, BlockPos pos) {
      BlockPos feet = player.getBlockPos();
      for (Direction direction : HORIZONTAL) {
         if (feet.offset(direction).equals(pos)) return true;
      }
      return false;
   }

   private static boolean isObsidian(BlockState state) {
      return state.isOf(Blocks.OBSIDIAN) || state.isOf(Blocks.CRYING_OBSIDIAN);
   }

   @Override
   public String getDisplayInfo() {
      return activePos == null ? null : phase.name();
   }

   private enum Phase {
      IDLE,
      GLASS_PENDING,
      MINING_GLASS,
      CRYSTAL,
      MINING_OBSIDIAN
   }
}
