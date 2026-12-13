package com.phantom.modules.impl.combat;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Queue;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Items;
import net.minecraft.network.packet.s2c.play.BlockBreakingProgressS2CPacket;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import com.phantom.Phantom;
import com.phantom.event.impl.entity.player.PreTickEvent;
import com.phantom.event.impl.input.KeyInputEvent;
import com.phantom.event.impl.network.PacketEvent;
import com.phantom.event.system.Subscribe;
import com.phantom.modules.Module;
import com.phantom.modules.impl.client.TargetsModule;
import com.phantom.modules.impl.world.SpeedMineModule;
import com.phantom.settings.Bind;
import com.phantom.settings.Setting;
import com.phantom.util.MathUtil;
import com.phantom.util.PlaceUtil;
import com.phantom.util.inventory.InventoryUtil;
import com.phantom.util.inventory.Result;

public class AutoMineModule extends Module {
   private static final double INVALID_SCORE = -1000.0;
   private static final Direction[] HORIZONTAL = new Direction[]{
      Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST
   };
   private final Setting<AutoMineModule.Logic> logic = this.mode("Logic", AutoMineModule.Logic.New);
   private final Setting<Double> range = this.num("Range", Double.valueOf(6.5), Double.valueOf(0.0), Double.valueOf(7.0));
   private final Setting<AutoMineModule.SortPriority> targetPriority = this.mode("Priority", AutoMineModule.SortPriority.Angle)
      .setVisibility(v -> this.logic.getValue() == AutoMineModule.Logic.New);
   private final Setting<Boolean> ignoreNakeds = this.bool("IgnoreNakeds", true);
   private final Setting<Boolean> fastUpdate = this.bool("FastUpdate", false).setVisibility(v -> this.logic.getValue() == AutoMineModule.Logic.New);
   private final Setting<Integer> fastUpdateRange = this.num("FastUpdateRange", Integer.valueOf(2), Integer.valueOf(1), Integer.valueOf(6))
      .setVisibility(v -> this.fastUpdate.getValue());
   private final Setting<Boolean> synergy = this.bool("Synergy", false).setVisibility(v -> this.logic.getValue() == AutoMineModule.Logic.New);
   private final Setting<AutoMineModule.ExtendBreakMode> extendBreakMode = this.mode("Extend", AutoMineModule.ExtendBreakMode.Long)
      .setVisibility(v -> this.logic.getValue() == AutoMineModule.Logic.New);
   private final Setting<Boolean> underMine = this.bool("UnderMine", true).setVisibility(v -> this.logic.getValue() == AutoMineModule.Logic.New);
   private final Setting<AutoMineModule.AntiSwimMode> antiSwim = this.mode("AntiSwim", AutoMineModule.AntiSwimMode.None)
      .setVisibility(v -> this.logic.getValue() == AutoMineModule.Logic.New);
   private final Setting<Bind> antiSwimBind = this.key("AntiSwimBind", Bind.none()).setVisibility(v -> this.logic.getValue() == AutoMineModule.Logic.New);
   private final Setting<AutoMineModule.AntiSurroundMode> antiSurroundMode = this.mode("AntiSurround", AutoMineModule.AntiSurroundMode.Auto)
      .setVisibility(v -> this.logic.getValue() == AutoMineModule.Logic.New);
   private final Setting<Boolean> antiSurroundInnerSnap = this.bool("InnerSnap", true);
   private final Setting<Boolean> antiSurroundOuterSnap = this.bool("OuterSnap", true);
   private final Setting<Double> antiSurroundOuterCooldown = this.num("OuterCooldown", Double.valueOf(0.1), Double.valueOf(0.0), Double.valueOf(1.0));
   private final Setting<Boolean> glassPush = this.bool("GlassPush", false).setVisibility(v -> this.logic.getValue() == AutoMineModule.Logic.New);
   private final Setting<Integer> glassAttempts = this.num("GlassAttempts", Integer.valueOf(2), Integer.valueOf(1), Integer.valueOf(5));
   private final Setting<Boolean> oldFace = this.bool("Face", true).setVisibility(v -> this.logic.getValue() == AutoMineModule.Logic.Old);
   private final Setting<Boolean> oldAntiCrawl = this.bool("AntiCrawl", false).setVisibility(v -> this.logic.getValue() == AutoMineModule.Logic.Old);
   private final Setting<Boolean> oldMatchTargetY = this.bool("MatchTargetY", true)
      .setVisibility(v -> this.logic.getValue() == AutoMineModule.Logic.Old && this.oldAntiCrawl.getValue());
   private final Setting<Boolean> oldGlassPlace = this.bool("GlassPlace", false).setVisibility(v -> this.logic.getValue() == AutoMineModule.Logic.Old);
   private final Setting<Double> oldGlassPlaceRange = this.num("GlassPlaceRange", Double.valueOf(4.0), Double.valueOf(1.0), Double.valueOf(6.0))
      .setVisibility(v -> this.logic.getValue() == AutoMineModule.Logic.Old && this.oldGlassPlace.getValue());
   private BlockPos oldGlassPos = null;
   private boolean oldGlassPlaced = false;
   private PlayerEntity targetPlayer = null;
   private AutoMineModule.CityBlock target1 = null;
   private AutoMineModule.CityBlock target2 = null;
   private BlockPos ignorePos = null;
   private long lastOuterPlaceTime = 0L;
   private boolean isTerrainFight = false;
   private BlockPos glassTargetPos = null;
   private int glassUsedAttempts = 0;
   private final Long2LongOpenHashMap enemyBreaking = new Long2LongOpenHashMap();
   private final Long2IntOpenHashMap breakingEntityId = new Long2IntOpenHashMap();
   private static final long ENEMY_BREAK_TTL_MS = 1000L;
   private final SpeedMineModule.MineFinishListener finishListener = this::onMineFinish;
   private boolean enabledSpeedMine;

   public boolean isTargetingAnything() {
      return this.target1 != null || this.target2 != null;
   }

   public AutoMineModule() {
      super("AutoMine", "Automatically mines blocks around a target. Requires SpeedMine.", Module.Category.COMBAT);
      this.antiSurroundInnerSnap
         .setVisibility(
            v -> this.antiSurroundMode.getValue() == AutoMineModule.AntiSurroundMode.Auto
                  || this.antiSurroundMode.getValue() == AutoMineModule.AntiSurroundMode.Inner
         );
      this.antiSurroundOuterSnap
         .setVisibility(
            v -> this.antiSurroundMode.getValue() == AutoMineModule.AntiSurroundMode.Auto
                  || this.antiSurroundMode.getValue() == AutoMineModule.AntiSurroundMode.Outer
         );
      this.antiSurroundOuterCooldown
         .setVisibility(
            v -> this.antiSurroundMode.getValue() == AutoMineModule.AntiSurroundMode.Auto
                  || this.antiSurroundMode.getValue() == AutoMineModule.AntiSurroundMode.Outer
         );
      this.glassAttempts.setVisibility(v -> this.glassPush.getValue());
   }

   @Override
   public void onEnable() {
      SpeedMineModule mine = Phantom.MODULE_MANAGER.getModuleByClass(SpeedMineModule.class);
      if (mine != null) {
         mine.addFinishListener(this.finishListener);
         if (!mine.isEnabled()) {
            mine.enable();
            this.enabledSpeedMine = true;
         }
      }

      this.enemyBreaking.clear();
      this.breakingEntityId.clear();
      this.lastOuterPlaceTime = 0L;
      this.resetOldGlass();
   }

   @Override
   public void onDisable() {
      SpeedMineModule mine = Phantom.MODULE_MANAGER.getModuleByClass(SpeedMineModule.class);
      if (mine != null) {
         mine.removeFinishListener(this.finishListener);
         if (this.enabledSpeedMine) {
            mine.disable();
         }
      }

      this.enabledSpeedMine = false;
      this.targetPlayer = null;
      this.target1 = this.target2 = null;
      this.ignorePos = null;
      this.enemyBreaking.clear();
      this.breakingEntityId.clear();
      this.resetGlass();
      this.resetOldGlass();
   }

   @Subscribe
   private void onPacket(PacketEvent.Receive event) {
      if (event.getPacket() instanceof BlockBreakingProgressS2CPacket pkt) {
         if (mc.player == null || pkt.getEntityId() != mc.player.getId()) {
            int progress = pkt.getProgress();
            long key = pkt.getPos().asLong();
            if (progress >= 0 && progress <= 9) {
               this.enemyBreaking.put(key, System.currentTimeMillis());
               this.breakingEntityId.put(key, pkt.getEntityId());
            } else {
               this.enemyBreaking.remove(key);
               this.breakingEntityId.remove(key);
            }
         }
      }
   }

   @Subscribe
   private void onKeyInput(KeyInputEvent event) {
      if (!this.antiSwimBind.getValue().isEmpty() && event.getAction() == 1) {
         if (event.getKey() == this.antiSwimBind.getValue().getKey()) {
            this.antiSwim.increaseEnum();
         }
      }
   }

   private boolean isBlockBeingBroken(BlockPos pos) {
      long ts = this.enemyBreaking.get(pos.asLong());
      return ts != 0L && System.currentTimeMillis() - ts < 1000L;
   }

   private boolean isBeingBrokenByFriend(BlockPos pos) {
      if (!this.isBlockBeingBroken(pos)) {
         return false;
      } else {
         if (mc.world.getEntityById(this.breakingEntityId.get(pos.asLong())) instanceof PlayerEntity p && Phantom.FRIEND_MANAGER.isFriend(p)) {
            return true;
         }

         return false;
      }
   }

   private void onMineFinish(BlockPos pos) {
      if (!nullCheck() && this.targetPlayer != null) {
         AutoMineModule.AntiSurroundMode swMode = this.antiSurroundMode.getValue();
         if (swMode != AutoMineModule.AntiSurroundMode.None) {
            AutoCrystalModule crystal = Phantom.MODULE_MANAGER.getModuleByClass(AutoCrystalModule.class);
            if (crystal != null && crystal.isEnabled()) {
               if (swMode == AutoMineModule.AntiSurroundMode.Auto || swMode == AutoMineModule.AntiSurroundMode.Outer) {
                  for (Direction dir : HORIZONTAL) {
                     BlockPos playerSurroundBlock = this.targetPlayer.getBlockPos().offset(dir);
                     if (pos.equals(playerSurroundBlock)) {
                        boolean outerReady = (double)(System.currentTimeMillis() - this.lastOuterPlaceTime)
                           > this.antiSurroundOuterCooldown.getValue() * 1000.0;
                        if (!outerReady) {
                           return;
                        }

                        Box checkBox = Box.of(Vec3d.ofCenter(playerSurroundBlock), 2.5, 3.0, 2.5);
                        Box blockHitbox = new Box(playerSurroundBlock);

                        for (BlockPos bp : iterate(checkBox)) {
                           if (bp.equals(pos) || mc.world.getBlockState(bp).isAir()) {
                              BlockState downState = mc.world.getBlockState(bp.down());
                              if (downState.isOf(Blocks.OBSIDIAN) || downState.isOf(Blocks.BEDROCK)) {
                                 Box crystalPlaceHitbox = new Box(
                                    (double)bp.getX(),
                                    (double)bp.getY(),
                                    (double)bp.getZ(),
                                    (double)(bp.getX() + 1),
                                    (double)(bp.getY() + 2),
                                    (double)(bp.getZ() + 1)
                                 );
                                 if (!this.intersectsEntity(crystalPlaceHitbox, e -> !e.isSpectator())) {
                                    Vec3d crystalPos = new Vec3d(
                                       (double)bp.getX() + 0.5, (double)bp.getY(), (double)bp.getZ() + 0.5
                                    );
                                    Box crystalHitbox = new Box(
                                       crystalPos.x - 1.0,
                                       crystalPos.y,
                                       crystalPos.z - 1.0,
                                       crystalPos.x + 1.0,
                                       crystalPos.y + 2.0,
                                       crystalPos.z + 1.0
                                    );
                                    if (crystalHitbox.intersects(blockHitbox)) {
                                       if (crystal.preplaceCrystal(bp.toImmutable(), this.antiSurroundOuterSnap.getValue())) {
                                          this.lastOuterPlaceTime = System.currentTimeMillis();
                                       }

                                       return;
                                    }
                                 }
                              }
                           }
                        }
                     }
                  }
               }

               if (swMode == AutoMineModule.AntiSurroundMode.Auto || swMode == AutoMineModule.AntiSurroundMode.Inner) {
                  for (Direction dirx : HORIZONTAL) {
                     BlockPos playerSurroundBlock = this.targetPlayer.getBlockPos().offset(dirx);
                     if (playerSurroundBlock.equals(pos)) {
                        crystal.preplaceCrystal(playerSurroundBlock, this.antiSurroundInnerSnap.getValue());
                     }
                  }
               }
            }
         }
      }
   }

   @Subscribe
   private void onPreTick(PreTickEvent event) {
      if (!nullCheck()) {
         this.update();
      }
   }

   private void update() {
      if (this.logic.getValue() == AutoMineModule.Logic.Old) {
         this.updateOld();
      } else {
         this.updateNew();
      }
   }

   private void updateNew() {
      SpeedMineModule mine = this.speedMine();
      if (mine == null) {
         SpeedMineModule sm = Phantom.MODULE_MANAGER.getModuleByClass(SpeedMineModule.class);
         if (sm != null && !sm.isEnabled()) {
            sm.enable();
            this.enabledSpeedMine = true;
         }
      } else {
         this.targetPlayer = this.selectTarget();
         if (this.targetPlayer == null) {
            this.amDbg("no target (range=" + this.range.getValue() + " nakeds=" + this.ignoreNakeds.getValue() + ")");
         } else {
            this.amDbg("target=" + this.targetPlayer.getName().getString());
            this.handleGlassPush(mine);
            BlockPos enemyFeetPos = this.targetPlayer.getBlockPos();
            BlockPos enemyHeadPos = enemyFeetPos.up();
            BlockState enemyHeadBlock = mc.world.getBlockState(enemyHeadPos);
            boolean shouldBreakEnemyHeadBlock = mine.inBreakRange(enemyHeadPos)
               && this.canBreak(enemyHeadPos, enemyHeadBlock)
               && (enemyHeadBlock.isOf(Blocks.OBSIDIAN) || enemyHeadBlock.isOf(Blocks.CRYING_OBSIDIAN));
            boolean antiSwimActive = false;
            AutoMineModule.CityBlock antiSwimSide = null;
            AutoMineModule.CityBlock antiSwimHead = null;
            if (shouldBreakEnemyHeadBlock) {
               AutoMineModule.AntiSwimMode mode = this.antiSwim.getValue();
               boolean trigger = mode == AutoMineModule.AntiSwimMode.Always
                  || mode == AutoMineModule.AntiSwimMode.MineOrSwim && this.targetPlayer.isCrawling()
                  || (mode == AutoMineModule.AntiSwimMode.Mine || mode == AutoMineModule.AntiSwimMode.MineOrSwim) && this.isBlockBeingBroken(enemyFeetPos);
               if (trigger) {
                  antiSwimActive = true;
                  Direction towardsMe = directionTowards(enemyFeetPos, mc.player.getBlockPos());
                  BlockPos sidePos = enemyHeadPos.offset(towardsMe);
                  BlockState sideState = mc.world.getBlockState(sidePos);
                  if (mine.inBreakRange(sidePos) && this.canBreak(sidePos, sideState)) {
                     antiSwimSide = new AutoMineModule.CityBlock();
                     antiSwimSide.blockPos = sidePos;
                     antiSwimSide.score = Double.MAX_VALUE;
                  }

                  antiSwimHead = new AutoMineModule.CityBlock();
                  antiSwimHead.blockPos = enemyHeadPos;
                  antiSwimHead.score = Double.MAX_VALUE;
               }
            }

            if (mine.hasDelayedDestroy()
               && enemyHeadBlock.isOf(Blocks.OBSIDIAN)
               && mc.world.getBlockState(enemyFeetPos).isAir()
               && enemyHeadPos.equals(mine.getRebreakBlockPos())) {
               this.amDbg("defer: waiting on head rebreak");
            } else {
               AutoCrystalModule crystal = Phantom.MODULE_MANAGER.getModuleByClass(AutoCrystalModule.class);
               if (crystal != null && crystal.isEnabled() && crystal.hasPendingPlacement()) {
                  this.amDbg("defer: AutoCrystal pending placement");
               } else {
                  if (antiSwimActive) {
                     this.target1 = antiSwimSide;
                     this.target2 = antiSwimHead;
                     this.ignorePos = this.target1 != null ? this.target1.blockPos : this.target2.blockPos;
                  } else {
                     this.findTargetBlocks();
                  }

                  if (this.fastUpdate.getValue()) {
                     this.cancelStaleMines(mine);
                  }

                  boolean isTargetingFeetBlock = this.target1 != null && this.target1.isFeetBlock || this.target2 != null && this.target2.isFeetBlock;
                  if (isTargetingFeetBlock
                     || !mine.canRebreakRebreakBlock()
                     || (this.target1 == null || !this.target1.blockPos.equals(mine.getRebreakBlockPos()))
                        && (this.target2 == null || !this.target2.blockPos.equals(mine.getRebreakBlockPos()))) {
                     boolean hasBothInProgress = mine.hasDelayedDestroy() && mine.hasRebreakBlock() && !mine.canRebreakRebreakBlock();
                     if (hasBothInProgress && !mine.hasFailingBlock()) {
                        this.amDbg("defer: both slots in progress");
                     } else if (this.target1 == null && this.target2 == null) {
                        this.amDbg("no target blocks found");
                     } else {
                        Queue<BlockPos> targetBlocks = new LinkedList<>();
                        if (this.target1 != null) {
                           targetBlocks.add(this.target1.blockPos);
                        }

                        if (this.target2 != null) {
                           targetBlocks.add(this.target2.blockPos);
                        }

                        while (!targetBlocks.isEmpty() && mine.alreadyBreaking(targetBlocks.peek())) {
                           targetBlocks.remove();
                        }

                        if (!targetBlocks.isEmpty()) {
                           BlockPos pos = targetBlocks.remove();
                           boolean ok = mine.silentBreakBlock(pos, 10.0);
                           this.amDbg("break " + pos.toShortString() + " -> " + (ok ? "sent" : "REJECTED"));
                        } else {
                           this.amDbg("all targets already breaking");
                        }
                     }
                  } else {
                     this.amDbg("defer: rebreak ready on target");
                  }
               }
            }
         }
      }
   }

   private void amDbg(String msg) {
   }

   private void updateOld() {
      SpeedMineModule mine = this.speedMine();
      if (mine == null) {
         SpeedMineModule sm = Phantom.MODULE_MANAGER.getModuleByClass(SpeedMineModule.class);
         if (sm != null && !sm.isEnabled()) {
            sm.enable();
            this.enabledSpeedMine = true;
         }
      } else {
         this.targetPlayer = this.selectTarget();
         if (this.targetPlayer == null) {
            this.resetOldGlass();
         } else {
            List<BlockPos> blocks = this.oldPriorityBlocks(this.targetPlayer);
            if (blocks.isEmpty()) {
               this.handleOldGlassPlace(mine);
            } else {
               BlockPos primary = blocks.get(0);
               if (mine.alreadyBreaking(primary)) {
                  if (blocks.size() > 1) {
                     mine.silentBreakBlock(blocks.get(1), 10.0);
                  }

                  this.handleOldGlassPlace(mine);
               } else {
                  mine.silentBreakBlock(primary, 10.0);
                  this.handleOldGlassPlace(mine);
               }
            }
         }
      }
   }

   private List<BlockPos> oldPriorityBlocks(PlayerEntity target) {
      List<BlockPos> result = new ArrayList<>(2);

      for (Function<PlayerEntity, List<BlockPos>> task : this.oldPriorityTasks()) {
         List<BlockPos> blocks = task.apply(target);
         if (blocks != null) {
            for (BlockPos pos : blocks) {
               if (this.isOldSurroundBlock(pos)) {
                  result.add(pos);
                  if (result.size() == 2) {
                     return result;
                  }
               }
            }
         }
      }

      return result;
   }

   private List<Function<PlayerEntity, List<BlockPos>>> oldPriorityTasks() {
      return List.of(this::oldAntiCrawlTask, this::oldStandingPhaseFill, this::oldCrouchingPhaseFill, this::oldSurroundFeet, this::oldSurroundFace);
   }

   private List<BlockPos> oldAntiCrawlTask(PlayerEntity target) {
      if (this.oldAntiCrawl.getValue() && target.isInSneakingPose() && this.isOldPhased(target)) {
         BlockPos pos = this.oldMatchTargetY.getValue()
            ? new BlockPos(target.getBlockX(), target.getBlockY(), target.getBlockZ())
            : target.getBlockPos();
         BlockState state = mc.world.getBlockState(pos);
         return state.isAir() ? List.of() : List.of(pos);
      } else {
         return List.of();
      }
   }

   private List<BlockPos> oldStandingPhaseFill(PlayerEntity target) {
      return !target.isInSneakingPose() && this.isOldPhased(target) ? this.oldNonAirInBox(target.getBoundingBox()) : List.of();
   }

   private List<BlockPos> oldCrouchingPhaseFill(PlayerEntity target) {
      return target.isInSneakingPose() && this.isOldPhased(target) ? this.oldNonAirInBox(target.getBoundingBox()) : List.of();
   }

   private List<BlockPos> oldNonAirInBox(Box bb) {
      List<BlockPos> blocks = new ArrayList<>();

      for (BlockPos p : iterate(bb)) {
         if (!mc.world.getBlockState(p).isAir()) {
            blocks.add(p.toImmutable());
         }
      }

      return blocks;
   }

   private List<BlockPos> oldSurroundFeet(PlayerEntity target) {
      return this.oldSurround(target, 0);
   }

   private List<BlockPos> oldSurroundFace(PlayerEntity target) {
      return this.oldFace.getValue() ? this.oldSurround(target, 1) : List.of();
   }

   private List<BlockPos> oldSurround(PlayerEntity player, int yOffset) {
      Set<BlockPos> candidates = this.oldSurroundCandidates(player, yOffset);
      List<BlockPos> result = new ArrayList<>();

      for (BlockPos pos : candidates) {
         if (!PlaceUtil.canPlace(pos) && this.isOldSurroundBlock(pos)) {
            result.add(pos);
         }
      }

      return result;
   }

   private Set<BlockPos> oldPossibleSurround(PlayerEntity player, int yOffset) {
      return this.oldSurroundCandidates(player, yOffset);
   }

   private Set<BlockPos> oldSurroundCandidates(PlayerEntity player, int yOffset) {
      Set<BlockPos> positions = new HashSet<>();
      Box bb = player.getBoundingBox();
      int y = (int)Math.floor(player.getY()) + yOffset;

      for (int x = (int)Math.floor(bb.minX); (double)x < Math.ceil(bb.maxX); x++) {
         for (int z = (int)Math.floor(bb.minZ); (double)z < Math.ceil(bb.maxZ); z++) {
            BlockPos base = new BlockPos(x, y, z);

            for (Direction dir : HORIZONTAL) {
               positions.add(base.offset(dir));
            }
         }
      }

      return positions;
   }

   private boolean isOldSurroundBlock(BlockPos pos) {
      BlockState state = mc.world.getBlockState(pos);
      if (!this.isOldPhased(this.targetPlayer) && !state.isAir() && PlaceUtil.canPlace(pos)) {
         return false;
      } else {
         if (!state.isAir()) {
            boolean tough = state.getBlock().getBlastResistance() >= 600.0F && !state.isOf(Blocks.BEDROCK);
            if (tough) {
               return true;
            }
         }

         return !state.isAir() ? false : this.targetPlayer != null && this.oldPossibleSurround(this.targetPlayer, 0).contains(pos);
      }
   }

   private boolean isOldPhased(PlayerEntity target) {
      if (target == null) {
         return false;
      } else {
         for (BlockPos p : iterate(target.getBoundingBox())) {
            BlockState state = mc.world.getBlockState(p);
            if (!state.isAir() && !state.getCollisionShape(mc.world, p).isEmpty()) {
               return true;
            }
         }

         return false;
      }
   }

   private void resetOldGlass() {
      this.oldGlassPos = null;
      this.oldGlassPlaced = false;
   }

   private void handleOldGlassPlace(SpeedMineModule mine) {
      if (this.oldGlassPlace.getValue() && this.targetPlayer != null) {
         List<BlockPos> blocks = this.oldPriorityBlocks(this.targetPlayer);
         if (!blocks.isEmpty()) {
            BlockPos pos = blocks.get(0);
            if (this.oldGlassPos == null || !this.oldGlassPos.equals(pos)) {
               this.oldGlassPos = pos.toImmutable();
               this.oldGlassPlaced = false;
            }

            BlockState state = mc.world.getBlockState(this.oldGlassPos);
            if (this.oldGlassPlaced) {
               if (state.isAir()) {
                  AutoCrystalModule crystal = Phantom.MODULE_MANAGER.getModuleByClass(AutoCrystalModule.class);
                  if (crystal != null && crystal.isEnabled()) {
                     crystal.preplaceCrystal(this.oldGlassPos, true);
                  }

                  this.resetOldGlass();
               } else if (!state.isOf(Blocks.GLASS)) {
                  this.resetOldGlass();
               }
            } else if (state.isAir()) {
               if (PlaceUtil.canPlace(this.oldGlassPos)
                  && !(Vec3d.ofCenter(this.oldGlassPos).distanceTo(mc.player.getEyePos()) > this.oldGlassPlaceRange.getValue())) {
                  Result glass = InventoryUtil.find(Items.GLASS, InventoryUtil.PLACE_SCOPE);
                  if (glass.found()) {
                     if (Phantom.PLACEMENT_MANAGER.enqueue(this.oldGlassPos, glass.slot())) {
                        this.oldGlassPlaced = true;
                     }
                  }
               }
            }
         }
      }
   }

   private void cancelStaleMines(SpeedMineModule mine) {
      BlockPos rebreak = mine.getRebreakBlockPos();
      if (this.isMineStale(rebreak) && !this.isCurrentTarget(rebreak)) {
         this.logStale("rebreak", rebreak);
         mine.cancelBreak(rebreak);
      }

      BlockPos delayed = mine.getDelayedDestroyBlockPos();
      if (this.isMineStale(delayed) && !this.isCurrentTarget(delayed)) {
         this.logStale("delayed", delayed);
         mine.cancelBreak(delayed);
      }
   }

   private boolean isCurrentTarget(BlockPos p) {
      return p == null ? false : this.target1 != null && p.equals(this.target1.blockPos) || this.target2 != null && p.equals(this.target2.blockPos);
   }

   private void logStale(String slot, BlockPos p) {
      if (p != null && this.targetPlayer != null) {
         BlockPos feet = this.targetPlayer.getBlockPos();
         this.amDbg(
            "stale-cancel "
               + slot
               + " "
               + p.toShortString()
               + " feet="
               + feet.toShortString()
               + " dx="
               + Math.abs(p.getX() - feet.getX())
               + " dz="
               + Math.abs(p.getZ() - feet.getZ())
               + " dy="
               + (p.getY() - feet.getY())
               + " range="
               + this.fastUpdateRange.getValue()
         );
      }
   }

   private boolean isMineStale(BlockPos minedPos) {
      if (minedPos != null && this.targetPlayer != null) {
         BlockPos feet = this.targetPlayer.getBlockPos();
         int range = this.fastUpdateRange.getValue();
         int dx = Math.abs(minedPos.getX() - feet.getX());
         int dz = Math.abs(minedPos.getZ() - feet.getZ());
         int dy = minedPos.getY() - feet.getY();
         return dx > range || dz > range || dy > range + 1 || dy < -range;
      } else {
         return false;
      }
   }

   private PlayerEntity selectTarget() {
      TargetsModule targets = Phantom.MODULE_MANAGER.getModuleByClass(TargetsModule.class);
      double rangeV = this.range.getValue();
      PlayerEntity best = null;
      double bestMetric = Double.MAX_VALUE;
      Box area = mc.player.getBoundingBox().expand(rangeV);

      for (Entity e : mc.world.getOtherEntities(mc.player, area)) {
         if (e instanceof PlayerEntity) {
            PlayerEntity player = (PlayerEntity)e;
            if (player != mc.player
               && player.isAlive()
               && !player.isDead()
               && !player.isSpectator()
               && (targets == null || targets.isValidTarget(player))
               && !(player.getEntityPos().distanceTo(mc.player.getEyePos()) > rangeV)
               && (!this.ignoreNakeds.getValue() || !this.isNaked(player))) {
               double metric = switch ((AutoMineModule.SortPriority)this.targetPriority.getValue()) {
                  case Angle -> this.angleTo(player);
                  case Distance -> mc.player.squaredDistanceTo(player);
               };
               if (metric < bestMetric) {
                  bestMetric = metric;
                  best = player;
               }
            }
         }
      }

      return best;
   }

   private double angleTo(PlayerEntity player) {
      float[] need = MathUtil.calcAngle(mc.player.getEyePos(), player.getEyePos());
      double dYaw = (double)MathUtil.wrapDegrees(need[0] - mc.player.getYaw());
      double dPitch = (double)(need[1] - mc.player.getPitch());
      return Math.sqrt(dYaw * dYaw + dPitch * dPitch);
   }

   private boolean isNaked(PlayerEntity p) {
      return p.getEquippedStack(EquipmentSlot.HEAD).isEmpty()
         && p.getEquippedStack(EquipmentSlot.CHEST).isEmpty()
         && p.getEquippedStack(EquipmentSlot.LEGS).isEmpty()
         && p.getEquippedStack(EquipmentSlot.FEET).isEmpty();
   }

   private void handleGlassPush(SpeedMineModule mine) {
      if (!this.glassPush.getValue()) {
         this.resetGlass();
      } else {
         AutoCrystalModule crystal = Phantom.MODULE_MANAGER.getModuleByClass(AutoCrystalModule.class);
         if (crystal == null || !crystal.isEnabled()) {
            this.resetGlass();
         } else if (!mine.canRebreakRebreakBlock()) {
            this.resetGlass();
         } else {
            BlockPos pos = mine.getRebreakBlockPos();
            if (pos == null) {
               this.resetGlass();
            } else if (this.isGoodRebreak(pos, this.inBedrockCase()) && crystal.isDesirablePlacement(pos)) {
               if (!pos.equals(this.glassTargetPos)) {
                  this.glassTargetPos = pos.toImmutable();
                  this.glassUsedAttempts = 0;
               }

               if (!this.itemInCrystalSpot(pos)) {
                  if (this.glassUsedAttempts > 0 && mc.world.getBlockState(pos).isAir()) {
                     crystal.preplaceCrystal(pos, true);
                  }

                  this.glassUsedAttempts = 0;
               } else if (this.glassUsedAttempts < this.glassAttempts.getValue()) {
                  if (mc.world.getBlockState(pos).isAir()) {
                     if (this.placeGlass(pos)) {
                        this.glassUsedAttempts++;
                        mine.holdRebreak(pos, 5);
                     }
                  }
               }
            } else {
               this.resetGlass();
            }
         }
      }
   }

   private boolean itemInCrystalSpot(BlockPos airPos) {
      Box box = new Box(airPos).stretch(0.0, 1.0, 0.0);

      for (Entity e : mc.world.getOtherEntities((Entity)null, box)) {
         if (e instanceof ItemEntity) {
            return true;
         }
      }

      return false;
   }

   private boolean placeGlass(BlockPos pos) {
      Result glass = InventoryUtil.find(Items.GLASS, InventoryUtil.PLACE_SCOPE);
      if (!glass.found()) {
         return false;
      } else if (!PlaceUtil.canPlace(pos)) {
         return false;
      } else if (!Phantom.PLACEMENT_MANAGER.enqueue(pos, glass.slot())) {
         return false;
      } else {
         Phantom.PLACEMENT_MANAGER.flushQueue();
         return true;
      }
   }

   private void resetGlass() {
      this.glassTargetPos = null;
      this.glassUsedAttempts = 0;
   }

   private void findTargetBlocks() {
      this.target1 = this.findCityBlock(null);
      this.ignorePos = this.target1 != null ? this.target1.blockPos : null;
      this.target2 = this.findCityBlock(this.target1 != null ? this.target1.blockPos : null);
   }

   private AutoMineModule.CityBlock findCityBlock(BlockPos exclude) {
      if (this.targetPlayer == null) {
         return null;
      } else {
         boolean inBedrock = this.inBedrockCase();
         this.isTerrainFight = !inBedrock && this.computeTerrainFight();
         Set<AutoMineModule.CheckPos> checkPositions = new HashSet<>();
         if (inBedrock) {
            this.addBedrockCaseCheckPositions(checkPositions);
         } else {
            this.addNormalCaseCheckPositions(checkPositions);
         }

         AutoMineModule.CityBlock bestBlock = new AutoMineModule.CityBlock();
         boolean set = false;

         for (AutoMineModule.CheckPos pos : checkPositions) {
            if (!pos.blockPos.equals(exclude)) {
               double score = this.evalCheckPos(pos, inBedrock);
               if (score != -1000.0 && score > bestBlock.score) {
                  bestBlock.score = score;
                  bestBlock.blockPos = pos.blockPos;
                  bestBlock.isFeetBlock = this.isBlockInFeet(pos.blockPos);
                  set = true;
               }
            }
         }

         return set ? bestBlock : null;
      }
   }

   private double evalCheckPos(AutoMineModule.CheckPos pos, boolean inBedrock) {
      SpeedMineModule mine = this.speedMine();
      if (mine == null) {
         return -1000.0;
      } else {
         BlockPos blockPos = pos.blockPos;
         BlockPos selfFeet = mc.player.getBlockPos();
         if (!blockPos.equals(selfFeet) && !blockPos.equals(selfFeet.up())) {
            BlockState block = mc.world.getBlockState(blockPos);
            boolean goodRebreak = this.isGoodRebreak(blockPos, inBedrock);
            if (block.isAir() && !goodRebreak) {
               return -1000.0;
            } else if (!this.canBreak(blockPos, block) && !goodRebreak) {
               return -1000.0;
            } else if (!mine.inBreakRange(blockPos)) {
               return -1000.0;
            } else if (this.synergy.getValue() && this.isBeingBrokenByFriend(blockPos)) {
               return -1000.0;
            } else {
               double score = inBedrock ? this.scoreBedrock(pos) : this.scoreNormal(pos);
               if (score == -1000.0) {
                  return -1000.0;
               } else {
                  if (goodRebreak) {
                     score += 40.0;
                  }

                  return score;
               }
            }
         } else {
            return -1000.0;
         }
      }
   }

   private boolean isGoodRebreak(BlockPos blockPos, boolean inBedrock) {
      SpeedMineModule mine = this.speedMine();
      if (mine == null || !mine.canRebreakRebreakBlock()) {
         return false;
      } else if (!blockPos.equals(mine.getRebreakBlockPos())) {
         return false;
      } else if (!inBedrock) {
         if (!blockPos.equals(this.targetPlayer.getBlockPos()) && !this.isBlockInFeet(blockPos)) {
            for (Direction dir : HORIZONTAL) {
               if (this.targetPlayer.getBlockPos().offset(dir).equals(blockPos)
                  && this.isCrystalBlock(this.targetPlayer.getBlockPos().offset(dir).down())) {
                  return true;
               }
            }

            return false;
         } else {
            return false;
         }
      } else {
         boolean isSelfTrapBlock = false;

         for (Direction dirx : HORIZONTAL) {
            if (this.targetPlayer.getBlockPos().up().offset(dirx).equals(blockPos)) {
               isSelfTrapBlock = true;
               break;
            }
         }

         boolean canFacePlace = mc.world.getBlockState(this.targetPlayer.getBlockPos().up()).isAir();
         return BlockPos.stream(this.targetFeetBox()).count() == 1L
            && (blockPos.equals(this.targetPlayer.getBlockPos().up(2)) || isSelfTrapBlock && canFacePlace);
      }
   }

   private void addNormalCaseCheckPositions(Set<AutoMineModule.CheckPos> checkPos) {
      Box feetBox = this.targetFeetBox();

      for (BlockPos raw : iterate(feetBox)) {
         checkPos.add(new AutoMineModule.CheckPos(raw.toImmutable(), AutoMineModule.CheckPosType.Feet));
      }

      for (BlockPos raw : iterate(feetBox)) {
         BlockPos feet = raw.toImmutable();

         for (Direction dir : HORIZONTAL) {
            BlockPos surround = feet.offset(dir);
            if (!this.isBlockInFeet(surround)) {
               checkPos.add(new AutoMineModule.CheckPos(surround, AutoMineModule.CheckPosType.Surround));
               if (this.underMine.getValue()) {
                  BlockPos base = surround.down();
                  if (this.canBreak(base, mc.world.getBlockState(base))) {
                     checkPos.add(new AutoMineModule.CheckPos(base, AutoMineModule.CheckPosType.TerrainBase));
                  }
               }

               switch ((AutoMineModule.ExtendBreakMode)this.extendBreakMode.getValue()) {
                  case None:
                  default:
                     break;
                  case Long:
                     checkPos.add(new AutoMineModule.CheckPos(surround.offset(dir), AutoMineModule.CheckPosType.Extend));
                     break;
                  case Corner:
                     Direction perpDir = this.getCornerPerpDir(dir);
                     if (perpDir != null) {
                        checkPos.add(new AutoMineModule.CheckPos(surround.offset(perpDir), AutoMineModule.CheckPosType.Extend));
                     }
               }
            }
         }
      }
   }

   private boolean computeTerrainFight() {
      Box feetBox = this.targetFeetBox();

      for (BlockPos feet : iterate(feetBox)) {
         for (Direction dir : HORIZONTAL) {
            BlockPos neighbor = feet.offset(dir);
            if (!this.isBlockInFeet(neighbor) && this.isCrystalBlock(neighbor.down())) {
               return false;
            }
         }
      }

      return true;
   }

   private void addBedrockCaseCheckPositions(Set<AutoMineModule.CheckPos> checkPos) {
      Box feetBox = this.targetFeetBox();
      boolean canFallDown = BlockPos.stream(feetBox).allMatch(bp -> !mc.world.getBlockState(bp.down()).isOf(Blocks.BEDROCK));
      boolean canBeHitUp = BlockPos.stream(feetBox).allMatch(bp -> !mc.world.getBlockState(bp.up(2)).isOf(Blocks.BEDROCK));

      for (BlockPos pos : iterate(feetBox)) {
         BlockPos p = pos.toImmutable();
         if (canFallDown) {
            checkPos.add(new AutoMineModule.CheckPos(p.down(), AutoMineModule.CheckPosType.Below));
         }

         if (canBeHitUp) {
            checkPos.add(new AutoMineModule.CheckPos(p.up(2), AutoMineModule.CheckPosType.Head));
         }

         checkPos.add(new AutoMineModule.CheckPos(p.up(), AutoMineModule.CheckPosType.FacePlace));

         for (Direction dir : HORIZONTAL) {
            checkPos.add(new AutoMineModule.CheckPos(p.up().offset(dir), AutoMineModule.CheckPosType.FacePlace));
         }

         checkPos.add(new AutoMineModule.CheckPos(p, AutoMineModule.CheckPosType.Surround));

         for (Direction dir : HORIZONTAL) {
            checkPos.add(new AutoMineModule.CheckPos(p.offset(dir), AutoMineModule.CheckPosType.Surround));
         }
      }
   }

   private double scoreNormal(AutoMineModule.CheckPos pos) {
      BlockPos blockPos = pos.blockPos;
      double score = 0.0;
      BlockState block = mc.world.getBlockState(blockPos);
      if (pos.type == AutoMineModule.CheckPosType.Feet) {
         BlockState headBlock = mc.world.getBlockState(blockPos.up());
         if (headBlock.isOf(Blocks.OBSIDIAN)) {
            score += 100.0;
         } else {
            if (block.isOf(Blocks.COBWEB)) {
               return -1000.0;
            }

            score += 50.0;
         }
      } else {
         if (pos.type == AutoMineModule.CheckPosType.Surround) {
            BlockState down = mc.world.getBlockState(blockPos.down());
            if (down.isAir()) {
               score += 35.0;
            } else if (!down.isOf(Blocks.OBSIDIAN) && !down.isOf(Blocks.BEDROCK)) {
               score += 10.0;
            } else {
               score += 55.0;
               boolean isPosAntiSurround = false;

               for (Direction dir : HORIZONTAL) {
                  BlockPos antiSurroundBlockPos = blockPos.offset(dir);
                  if (this.targetPlayer.squaredDistanceTo(Vec3d.ofCenter(blockPos)) < 4.0
                     && this.getBlockStateIgnore(antiSurroundBlockPos).isAir()
                     && this.isCrystalBlock(antiSurroundBlockPos.down())) {
                     isPosAntiSurround = true;
                     break;
                  }
               }

               if (isPosAntiSurround) {
                  score += 25.0;
               }
            }
         }

         if (pos.type == AutoMineModule.CheckPosType.Extend) {
            score += 20.0;
         }

         if (pos.type == AutoMineModule.CheckPosType.TerrainBase) {
            score += this.isTerrainFight ? 30.0 : 1.0;
         }
      }

      double d = this.targetPlayer.getEntityPos().distanceTo(Vec3d.ofCenter(blockPos));
      score += 10.0 / d;
      Vec3d velocity = this.targetPlayer.getVelocity();
      if (velocity.horizontalLengthSquared() > 0.001) {
         Vec3d moveDir = new Vec3d(velocity.x, 0.0, velocity.z).normalize();
         Vec3d toBlock = Vec3d.ofCenter(blockPos).subtract(this.targetPlayer.getEntityPos()).normalize();
         double dot = moveDir.dotProduct(toBlock);
         if (dot > 0.0) {
            score += dot * 5.0;
         }
      }

      return score;
   }

   private double scoreBedrock(AutoMineModule.CheckPos pos) {
      BlockPos blockPos = pos.blockPos;
      double score = 0.0;
      if (blockPos.getY() == this.targetPlayer.getBlockY() + 2 || blockPos.getY() == this.targetPlayer.getBlockY() - 1) {
         score += 10.0;
      }

      if (BlockPos.stream(this.targetFeetBox()).count() == 1L) {
         boolean canMineFaceBlock = !mc.world.getBlockState(this.targetPlayer.getBlockPos().up()).isOf(Blocks.BEDROCK);
         if (canMineFaceBlock) {
            if (blockPos.equals(this.targetPlayer.getBlockPos().up())) {
               score += 20.0;
            } else {
               boolean isSelfTrapBlock = false;

               for (Direction dir : HORIZONTAL) {
                  if (this.targetPlayer.getBlockPos().up().offset(dir).equals(blockPos)) {
                     isSelfTrapBlock = true;
                     break;
                  }
               }

               if (isSelfTrapBlock) {
                  score += 7.5;
               }
            }
         }
      }

      double d = this.targetPlayer.getEntityPos().distanceTo(Vec3d.ofCenter(blockPos));
      return score + 10.0 / d;
   }

   private SpeedMineModule speedMine() {
      SpeedMineModule m = Phantom.MODULE_MANAGER.getModuleByClass(SpeedMineModule.class);
      return m != null && m.isEnabled() ? m : null;
   }

   private Box targetFeetBox() {
      Box bb = this.targetPlayer.getBoundingBox().contract(0.01, 0.1, 0.01);
      double feetY = this.targetPlayer.getY();
      return new Box(bb.minX, feetY, bb.minZ, bb.maxX, feetY + 0.1, bb.maxZ);
   }

   private boolean inBedrockCase() {
      return BlockPos.stream(this.targetFeetBox()).anyMatch(bp -> mc.world.getBlockState(bp).isOf(Blocks.BEDROCK));
   }

   private boolean isBlockInFeet(BlockPos blockPos) {
      Box feetBox = this.targetFeetBox();

      for (BlockPos pos : BlockPos.iterate(
         MathHelper.floor(feetBox.minX),
         MathHelper.floor(feetBox.minY),
         MathHelper.floor(feetBox.minZ),
         MathHelper.floor(feetBox.maxX),
         MathHelper.floor(feetBox.maxY),
         MathHelper.floor(feetBox.maxZ)
      )) {
         if (blockPos.equals(pos)) {
            return true;
         }
      }

      return false;
   }

   private boolean isCrystalBlock(BlockPos blockPos) {
      BlockState s = mc.world.getBlockState(blockPos);
      return s.isOf(Blocks.OBSIDIAN) || s.isOf(Blocks.BEDROCK);
   }

   private BlockState getBlockStateIgnore(BlockPos blockPos) {
      if (blockPos == null) {
         return Blocks.AIR.getDefaultState();
      } else {
         return blockPos.equals(this.ignorePos) ? Blocks.AIR.getDefaultState() : mc.world.getBlockState(blockPos);
      }
   }

   private boolean canBreak(BlockPos pos, BlockState state) {
      if (state.isAir()) {
         return false;
      } else {
         return !state.isOf(Blocks.FIRE) && !state.isOf(Blocks.SOUL_FIRE)
            ? state.getHardness(mc.world, pos) >= 0.0F
            : false;
      }
   }

   private boolean intersectsEntity(Box box, Predicate<Entity> pred) {
      for (Entity e : mc.world.getOtherEntities((Entity)null, box)) {
         if (pred.test(e)) {
            return true;
         }
      }

      return false;
   }

   private static Iterable<BlockPos> iterate(Box box) {
      return BlockPos.iterate(
         MathHelper.floor(box.minX),
         MathHelper.floor(box.minY),
         MathHelper.floor(box.minZ),
         MathHelper.floor(box.maxX),
         MathHelper.floor(box.maxY),
         MathHelper.floor(box.maxZ)
      );
   }

   private Direction getCornerPerpDir(Direction dir) {
      return switch (dir) {
         case NORTH -> Direction.EAST;
         case SOUTH -> Direction.WEST;
         case EAST -> Direction.NORTH;
         case WEST -> Direction.SOUTH;
         default -> null;
      };
   }

   private static Direction directionTowards(BlockPos from, BlockPos to) {
      double dx = (double)(to.getX() - from.getX());
      double dz = (double)(to.getZ() - from.getZ());
      if (Math.abs(dx) >= Math.abs(dz)) {
         return dx >= 0.0 ? Direction.EAST : Direction.WEST;
      } else {
         return dz >= 0.0 ? Direction.SOUTH : Direction.NORTH;
      }
   }

   public PlayerEntity getTargetPlayer() {
      return this.targetPlayer;
   }

   @Override
   public String getDisplayInfo() {
      return this.targetPlayer != null ? this.targetPlayer.getName().getString() : null;
   }

   private static enum AntiSurroundMode {
      None,
      Inner,
      Outer,
      Auto;

      private AntiSurroundMode() {
      }
   }

   private static enum AntiSwimMode {
      None,
      Always,
      Mine,
      MineOrSwim;

      private AntiSwimMode() {
      }
   }

   private static final class CheckPos {
      final BlockPos blockPos;
      final AutoMineModule.CheckPosType type;

      CheckPos(BlockPos blockPos, AutoMineModule.CheckPosType type) {
         this.blockPos = blockPos;
         this.type = type;
      }

      @Override
      public int hashCode() {
         return this.blockPos.hashCode() * 31 + this.type.ordinal();
      }

      @Override
      public boolean equals(Object o) {
         if (o instanceof AutoMineModule.CheckPos other && other.type == this.type && other.blockPos.equals(this.blockPos)) {
            return true;
         }

         return false;
      }
   }

   private static enum CheckPosType {
      Feet,
      Surround,
      Extend,
      FacePlace,
      Head,
      Below,
      TerrainBase;

      private CheckPosType() {
      }
   }

   private static class CityBlock {
      BlockPos blockPos;
      double score;
      boolean isFeetBlock = false;

      private CityBlock() {
      }
   }

   private static enum ExtendBreakMode {
      None,
      Long,
      Corner;

      private ExtendBreakMode() {
      }
   }

   public static enum Logic {
      Old,
      New;

      private Logic() {
      }
   }

   public static enum SortPriority {
      Angle,
      Distance;

      private SortPriority() {
      }
   }
}
