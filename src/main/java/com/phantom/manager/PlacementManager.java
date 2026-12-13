package com.phantom.manager;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;
import net.minecraft.block.AnvilBlock;
import net.minecraft.block.BedBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.BlockWithEntity;
import net.minecraft.block.Blocks;
import net.minecraft.block.ButtonBlock;
import net.minecraft.block.DoorBlock;
import net.minecraft.block.FenceGateBlock;
import net.minecraft.block.LeverBlock;
import net.minecraft.block.NoteBlock;
import net.minecraft.block.TrapdoorBlock;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.client.network.PendingUpdateManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.c2s.play.HandSwingC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket.Action;
import net.minecraft.network.packet.c2s.play.PlayerInteractBlockC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateSelectedSlotC2SPacket;
import net.minecraft.network.packet.s2c.play.BlockUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.BundleS2CPacket;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.state.property.Properties;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Direction.Axis;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import org.jetbrains.annotations.Nullable;
import com.phantom.Phantom;
import com.phantom.event.impl.entity.player.TickEvent;
import com.phantom.event.impl.network.PacketEvent;
import com.phantom.event.system.Subscribe;
import com.phantom.features.Feature;
import com.phantom.modules.impl.combat.OffhandModule;
import com.phantom.mixin.client.ClientLevelAccessor;
import com.phantom.util.MathUtil;
import com.phantom.util.PlaceUtil;
import com.phantom.util.inventory.InventoryUtil;

public class PlacementManager extends Feature {
   public static boolean PLACE_SWING = false;
   private static final int WINDOW_LIMIT = 9;
   private static final long WINDOW_MS = 300L;
   private static final long PER_BLOCK_COOLDOWN_MS = 30L;
   private final ArrayDeque<Long> recentPlacements = new ArrayDeque<>();
   private final Map<BlockPos, Long> sentAt = new ConcurrentHashMap<>();
   private final Queue<PlacementManager.PlacementTask> queue = new ArrayDeque<>();
   private final Set<BlockPos> queued = new HashSet<>();
   private boolean placing = false;
   /** Set by placeAir: the next click is an air place even if a neighbour could be clicked. */
   private boolean forceAir = false;
   private boolean wasUsingItem = false;
   private int lastSwapSequenceTick = -1;
   private final CopyOnWriteArrayList<PlacementManager.PlacementListener> listeners = new CopyOnWriteArrayList<>();

   private boolean swapSequenceAvailable() {
      return mc.player == null || mc.player.age != this.lastSwapSequenceTick;
   }

   private static int containerSlotOf(int slot) {
      return slot < 9 ? slot + 36 : slot;
   }

   private static boolean isInventorySlot(int slot) {
      return slot > 8;
   }

   private boolean canAltSwap() {
      return mc.player != null && mc.player.currentScreenHandler.syncId == 0;
   }

   private int altSwapIn(int slot) {
      return isInventorySlot(slot) ? -1 : slot;
   }

   private void altSwapOut(int slot, int hotbarSlot) {
   }

   private void markSwapSequenceUsed() {
      if (mc.player != null) {
         this.lastSwapSequenceTick = mc.player.age;
      }
   }

   public void addListener(PlacementManager.PlacementListener listener) {
      this.listeners.addIfAbsent(listener);
   }

   public void removeListener(PlacementManager.PlacementListener listener) {
      this.listeners.remove(listener);
   }

   public PlacementManager() {
      EVENT_BUS.register(this);
   }

   public boolean enqueue(BlockPos pos, int hotbarSlot) {
      if (this.isOnCooldown(pos)) {
         return false;
      } else {
         return !this.queued.add(pos) ? false : this.queue.offer(new PlacementManager.PlacementTask(pos, null, hotbarSlot));
      }
   }

   public boolean enqueue(BlockPos pos, Direction face, int hotbarSlot) {
      if (this.isOnCooldown(pos)) {
         return false;
      } else {
         return !this.queued.add(pos) ? false : this.queue.offer(new PlacementManager.PlacementTask(pos, face, hotbarSlot));
      }
   }

   private boolean isOnCooldown(BlockPos pos) {
      Long last = this.sentAt.get(pos);
      if (last == null) {
         return false;
      } else if (System.currentTimeMillis() - last >= 30L) {
         this.sentAt.remove(pos, last);
         return false;
      } else {
         return true;
      }
   }

   public void clearQueue() {
      this.queue.clear();
      this.queued.clear();
   }

   public void removeQueuedFor(Predicate<BlockPos> filter) {
      this.queue.removeIf(task -> {
         if (filter.test(task.pos())) {
            this.queued.remove(task.pos());
            return true;
         } else {
            return false;
         }
      });
   }

   public void forceResetPlaceCooldown(BlockPos pos) {
      this.sentAt.remove(pos);
   }

   public boolean hasPending() {
      return !this.queue.isEmpty();
   }

   public boolean isPlacing() {
      return this.placing;
   }

   @Subscribe
   private void onTick(TickEvent event) {
      if (nullCheck()) {
         this.wasUsingItem = false;
      } else {
         this.flushQueue();
         this.wasUsingItem = mc.player.isUsingItem();
      }
   }

   private boolean usingItemAnyTick() {
      return mc.player.isUsingItem() || this.wasUsingItem;
   }

   public void flushQueue() {
      if (!nullCheck()) {
         long now = System.currentTimeMillis();

         while (!this.recentPlacements.isEmpty() && now - this.recentPlacements.peekFirst() >= 300L) {
            this.recentPlacements.pollFirst();
         }

         if (!this.usingItemAnyTick()) {
            OffhandModule offhand = Phantom.MODULE_MANAGER.getModuleByClass(OffhandModule.class);
            if (offhand == null || !offhand.shouldDeferForEat()) {
               if (this.swapSequenceAvailable()) {
                  int budget = 9 - this.recentPlacements.size();
                  if (budget > 0) {
                     List<PlacementManager.PreparedClick> ready = new ArrayList<>();
                     List<PlacementManager.PlacementTask> deferred = new ArrayList<>();
                     int burstSlot = -1;

                     while (ready.size() < budget && !this.queue.isEmpty()) {
                        PlacementManager.PlacementTask task = this.queue.poll();
                        if (burstSlot != -1 && task.hotbarSlot() != burstSlot) {
                           deferred.add(task);
                        } else {
                           this.queued.remove(task.pos());
                           PlacementManager.PreparedClick prepared = this.prepareClick(task);
                           if (prepared != null) {
                              ready.add(prepared);
                              burstSlot = task.hotbarSlot();
                           }
                        }
                     }

                     for (PlacementManager.PlacementTask task : deferred) {
                        this.queue.offer(task);
                     }

                     if (!ready.isEmpty()) {
                        boolean sent = false;
                        this.placing = true;

                        try {
                           int originalSlot = Phantom.SWAP_MANAGER.serverSlot();
                           int useSlot = this.altSwapIn(burstSlot);
                           if (useSlot >= 0) {
                              try {
                                 this.sendBurst(ready, useSlot, originalSlot);
                                 if (useSlot != originalSlot) {
                                    mc.getNetworkHandler().sendPacket(new UpdateSelectedSlotC2SPacket(originalSlot));
                                 }

                                 sent = true;
                              } finally {
                                 this.altSwapOut(burstSlot, useSlot);
                              }
                           }
                        } finally {
                           this.placing = false;
                        }

                        if (sent) {
                           this.markSwapSequenceUsed();
                           long stamp = System.currentTimeMillis();

                           for (PlacementManager.PreparedClick p : ready) {
                              this.sentAt.put(p.pos(), stamp);
                              this.recentPlacements.addLast(stamp);
                           }
                        }
                     }
                  }
               }
            }
         }
      }
   }

   public List<BlockPos> placeBatchOffhand(List<BlockPos> positions, int hotbarSlot) {
      if (!nullCheck() && !positions.isEmpty()) {
         long now = System.currentTimeMillis();

         while (!this.recentPlacements.isEmpty() && now - this.recentPlacements.peekFirst() >= 300L) {
            this.recentPlacements.pollFirst();
         }

         if (this.usingItemAnyTick()) {
            return List.of();
         } else {
            OffhandModule offhand = Phantom.MODULE_MANAGER.getModuleByClass(OffhandModule.class);
            if (offhand != null && offhand.shouldDeferForEat()) {
               return List.of();
            } else if (!this.swapSequenceAvailable()) {
               return List.of();
            } else {
               int budget = 9 - this.recentPlacements.size();
               if (budget <= 0) {
                  return List.of();
               } else {
                  List<PlacementManager.PreparedClick> ready = new ArrayList<>();

                  for (BlockPos pos : positions) {
                     if (ready.size() >= budget) {
                        break;
                     }

                     if (!this.isOnCooldown(pos)) {
                        PlacementManager.PreparedClick prepared = this.prepareClick(new PlacementManager.PlacementTask(pos, null, hotbarSlot));
                        if (prepared != null) {
                           ready.add(prepared);
                        }
                     }
                  }

                  if (ready.isEmpty()) {
                     return List.of();
                  } else {
                     boolean sent = false;
                     this.placing = true;

                     try {
                        int originalSlot = Phantom.SWAP_MANAGER.serverSlot();
                        int useSlot = this.altSwapIn(hotbarSlot);
                        if (useSlot >= 0) {
                           try {
                              this.sendBurst(ready, useSlot, originalSlot);
                              if (useSlot != originalSlot) {
                                 mc.getNetworkHandler().sendPacket(new UpdateSelectedSlotC2SPacket(originalSlot));
                              }

                              sent = true;
                           } finally {
                              this.altSwapOut(hotbarSlot, useSlot);
                           }
                        }
                     } finally {
                        this.placing = false;
                     }

                     if (!sent) {
                        return List.of();
                     } else {
                        this.markSwapSequenceUsed();
                        long stamp = System.currentTimeMillis();
                        List<BlockPos> placed = new ArrayList<>(ready.size());

                        for (PlacementManager.PreparedClick p : ready) {
                           this.sentAt.put(p.pos(), stamp);
                           this.recentPlacements.addLast(stamp);
                           placed.add(p.pos());
                        }

                        return placed;
                     }
                  }
               }
            }
         }
      } else {
         return List.of();
      }
   }

   @Nullable
   public BlockHitResult prepareAirPlaceHit(BlockPos pos) {
      if (this.isOnCooldown(pos)) {
         return null;
      } else if (!PlaceUtil.canPlace(pos)) {
         return null;
      } else {
         Vec3d eye = mc.player.getEyePos();
         Direction bestSide = null;
         double bestDistSq = Double.MAX_VALUE;

         for (Direction side : Direction.values()) {
            BlockPos neighbour = pos.offset(side);
            BlockState state = mc.world.getBlockState(neighbour);
            if (!state.isAir() && state.getFluidState().isEmpty() && !this.isInteractable(state.getBlock())) {
               Vec3d hit = Vec3d.ofCenter(pos).offset(side, 0.5);
               Vec3d normal = new Vec3d((double)(-side.getOffsetX()), (double)(-side.getOffsetY()), (double)(-side.getOffsetZ()));
               if (!(eye.subtract(hit).dotProduct(normal) <= 0.01)) {
                  double distSq = eye.squaredDistanceTo(hit);
                  if (distSq < bestDistSq) {
                     bestDistSq = distSq;
                     bestSide = side;
                  }
               }
            }
         }

         if (bestSide != null) {
            return new BlockHitResult(Vec3d.ofCenter(pos).offset(bestSide, 0.5), bestSide.getOpposite(), pos.offset(bestSide), false);
         } else {
            Direction dir = this.getAirPlaceDirection(pos);
            return new BlockHitResult(this.getAirPlaceHitPos(pos, dir), dir, pos, false);
         }
      }
   }

   /** True while the shared placement window (9 places / 300 ms across every module) still has room. */
   public boolean hasPlaceBudget() {
      long now = System.currentTimeMillis();
      while (!this.recentPlacements.isEmpty() && now - this.recentPlacements.peekFirst() >= 300L) {
         this.recentPlacements.pollFirst();
      }
      return this.recentPlacements.size() < 9;
   }

   public void notePlacement(BlockPos pos) {
      long stamp = System.currentTimeMillis();
      this.sentAt.put(pos, stamp);
      this.recentPlacements.addLast(stamp);
   }

   @Nullable
   public Direction getPlaceSide(BlockPos pos) {
      Vec3d eye = mc.player.getEyePos();
      double bestDistSq = Double.MAX_VALUE;
      Direction bestSide = null;

      for (Direction side : Direction.values()) {
         BlockPos neighbour = pos.offset(side);
         BlockState neighborState = mc.world.getBlockState(neighbour);
         if (!neighborState.isAir() && neighborState.getFluidState().isEmpty() && !this.isInteractable(neighborState.getBlock())) {
            double dx = (double)neighbour.getX() + 0.5 - eye.x;
            double dy = (double)neighbour.getY() + 0.5 - eye.y;
            double dz = (double)neighbour.getZ() + 0.5 - eye.z;
            double distSq = dx * dx + dy * dy + dz * dz;
            if (distSq < bestDistSq) {
               bestDistSq = distSq;
               bestSide = side;
            }
         }
      }

      return bestSide;
   }

   private boolean isInteractable(Block block) {
      return block instanceof BlockWithEntity
         || block instanceof DoorBlock
         || block instanceof TrapdoorBlock
         || block instanceof FenceGateBlock
         || block instanceof ButtonBlock
         || block instanceof LeverBlock
         || block instanceof BedBlock
         || block instanceof NoteBlock
         || block instanceof AnvilBlock;
   }

   @Nullable
   private PlacementManager.PreparedClick prepareClick(PlacementManager.PlacementTask task) {
      BlockPos pos = task.pos();
      if (!PlaceUtil.canPlace(pos)) {
         return null;
      } else {
         Direction dir = this.forceAir ? null : task.face() != null ? task.face() : this.getPlaceSide(pos);
         BlockPos neighbour;
         Vec3d hitPos;
         Direction hitSide;
         if (dir == null) {
            Direction airDir = this.getAirPlaceDirection(pos);
            neighbour = pos;
            hitPos = this.getAirPlaceHitPos(pos, airDir);
            hitSide = airDir;
         } else {
            neighbour = pos.offset(dir);
            hitPos = Vec3d.ofCenter(pos).offset(dir, 0.5);
            hitSide = dir.getOpposite();
         }

         ItemStack stack = mc.player.getInventory().getStack(task.hotbarSlot());
         if (stack.getItem() instanceof BlockItem blockItem) {
            BlockState desired = blockItem.getBlock().getDefaultState();
            PlacementManager.AdjustedHit adjusted = this.adjustHitForAxisBlock(pos, desired, hitPos, hitSide);
            if (adjusted != null) {
               hitSide = adjusted.hitSide();
               hitPos = adjusted.hitPos();
            }
         }

         return new PlacementManager.PreparedClick(pos, neighbour, hitPos, hitSide, task.hotbarSlot());
      }
   }

   private boolean sendBurst(List<PlacementManager.PreparedClick> group, int slot, int currentSelected) {
      ClientPlayNetworkHandler conn = mc.getNetworkHandler();
      boolean changed = slot != currentSelected;
      if (changed) {
         conn.sendPacket(new UpdateSelectedSlotC2SPacket(slot));
      }

      conn.sendPacket(new PlayerActionC2SPacket(Action.SWAP_ITEM_WITH_OFFHAND, BlockPos.ORIGIN, Direction.DOWN));

      for (PlacementManager.PreparedClick click : group) {
         int sequence = ((ClientLevelAccessor)mc.world).phantom$getBlockStatePredictionHandler().incrementSequence().getSequence();
         conn.sendPacket(new PlayerInteractBlockC2SPacket(Hand.OFF_HAND, new BlockHitResult(click.hitPos(), click.hitSide(), click.neighbour(), false), sequence));
      }

      conn.sendPacket(new PlayerActionC2SPacket(Action.SWAP_ITEM_WITH_OFFHAND, BlockPos.ORIGIN, Direction.DOWN));
      return changed;
   }

   @Nullable
   private PlacementManager.AdjustedHit adjustHitForAxisBlock(BlockPos pos, BlockState desiredState, Vec3d hitPos, Direction hitSide) {
      if (desiredState == null || pos == null || hitPos == null || hitSide == null) {
         return null;
      } else if (!desiredState.contains(Properties.AXIS)) {
         return null;
      } else {
         Axis axis = (Axis)desiredState.get(Properties.AXIS);

         Direction adjustedSide = switch (axis) {
            case X -> Direction.EAST;
            case Z -> Direction.SOUTH;
            case Y -> Direction.UP;
            default -> throw new MatchException(null, null);
         };
         Vec3d adjustedPos = this.getAirPlaceHitPos(pos, adjustedSide);
         return new PlacementManager.AdjustedHit(adjustedPos, adjustedSide);
      }
   }

   private Direction getAirPlaceDirection(BlockPos pos) {
      if (mc.player == null) {
         return Direction.UP;
      } else {
         Vec3d eyePos = mc.player.getEyePos();
         Direction bestDir = Direction.UP;
         double bestDist = Double.MAX_VALUE;

         for (Direction d : Direction.values()) {
            Vec3d face = this.getAirPlaceHitPos(pos, d);
            double dist = eyePos.squaredDistanceTo(face);
            if (dist < bestDist) {
               bestDist = dist;
               bestDir = d;
            }
         }

         return bestDir;
      }
   }

   private Vec3d getAirPlaceHitPos(BlockPos pos, @Nullable Direction dir) {
      Vec3d hit = Vec3d.ofCenter(pos);
      if (dir != null) {
         hit = hit.add((double)dir.getOffsetX() * 0.5, (double)dir.getOffsetY() * 0.5, (double)dir.getOffsetZ() * 0.5);
      }

      return hit;
   }

   @Subscribe
   private void onPacketReceive(PacketEvent.Receive event) {
      Packet<?> packet = event.getPacket();
      if (packet instanceof BlockUpdateS2CPacket bup) {
         this.handleBlockUpdate(bup);
      } else if (packet instanceof BundleS2CPacket bundle) {
         for (Packet<?> sub : bundle.getPackets()) {
            if (sub instanceof BlockUpdateS2CPacket bup) {
               this.handleBlockUpdate(bup);
            }
         }
      }
   }

   private void handleBlockUpdate(BlockUpdateS2CPacket packet) {
      BlockPos pos = packet.getPos().toImmutable();
      this.sentAt.remove(pos);
      if (!this.listeners.isEmpty()) {
         boolean nowAir = packet.getState().isAir();
         mc.execute(() -> {
            for (PlacementManager.PlacementListener listener : this.listeners) {
               listener.onBlockUpdate(pos, nowAir);
            }

            this.flushQueue();
         });
      }
   }

   /** Same as placeDirect, but always an air place (no neighbour face clicked), same budget and cooldowns. */
   public boolean placeAir(BlockPos pos, int hotbarSlot) {
      this.forceAir = true;
      try {
         return this.placeDirect(pos, null, hotbarSlot);
      } finally {
         this.forceAir = false;
      }
   }

   public boolean placeDirect(BlockPos pos, @Nullable Direction face, int hotbarSlot) {
      if (nullCheck()) {
         return false;
      } else {
         long now = System.currentTimeMillis();

         while (!this.recentPlacements.isEmpty() && now - this.recentPlacements.peekFirst() >= 300L) {
            this.recentPlacements.pollFirst();
         }

         if (this.usingItemAnyTick()) {
            return false;
         } else {
            OffhandModule offhand = Phantom.MODULE_MANAGER.getModuleByClass(OffhandModule.class);
            if (offhand != null && offhand.shouldDeferForEat()) {
               return false;
            } else if (this.recentPlacements.size() >= 9) {
               return false;
            } else if (this.isOnCooldown(pos)) {
               return false;
            } else {
               PlacementManager.PreparedClick click = this.prepareClick(new PlacementManager.PlacementTask(pos, face, hotbarSlot));
               if (click == null) {
                  return false;
               } else {
                  boolean sent = false;
                  this.placing = true;

                  try {
                     int originalSlot = Phantom.SWAP_MANAGER.serverSlot();
                     int useSlot = this.altSwapIn(hotbarSlot);
                     if (useSlot >= 0) {
                        try {
                           this.sendBurst(List.of(click), useSlot, originalSlot);
                           if (useSlot != originalSlot) {
                              mc.getNetworkHandler().sendPacket(new UpdateSelectedSlotC2SPacket(originalSlot));
                           }

                           sent = true;
                        } finally {
                           this.altSwapOut(hotbarSlot, useSlot);
                        }
                     }
                  } finally {
                     this.placing = false;
                  }

                  if (!sent) {
                     return false;
                  } else {
                     long stamp = System.currentTimeMillis();
                     this.sentAt.put(click.pos(), stamp);
                     this.recentPlacements.addLast(stamp);
                     return true;
                  }
               }
            }
         }
      }
   }

   public boolean placeCrystal(BlockPos base, int hotbarSlot) {
      return this.placeCrystal(base, hotbarSlot, false);
   }

   public boolean placeCrystal(BlockPos base, int hotbarSlot, boolean trustBase) {
      boolean altSwap = isInventorySlot(hotbarSlot);
      if (altSwap) {
         if (this.usingItemAnyTick()) {
            return false;
         }

         OffhandModule offhand = Phantom.MODULE_MANAGER.getModuleByClass(OffhandModule.class);
         if (offhand != null && offhand.shouldDeferForEat()) {
            return false;
         }

         if (this.hasPending()) {
            this.flushQueue();
         }

         if (!this.swapSequenceAvailable()) {
            return false;
         }
      }

      BlockHitResult hit = this.computeCrystalHit(base, trustBase);
      if (hit == null) {
         return false;
      } else {
         int useSlot = this.altSwapIn(hotbarSlot);
         if (useSlot < 0) {
            return false;
         } else {
            try {
               ClientPlayNetworkHandler conn = mc.getNetworkHandler();
               int originalSlot = Phantom.SWAP_MANAGER.serverSlot();
               boolean needSlotSwap = useSlot != originalSlot;
               if (needSlotSwap) {
                  conn.sendPacket(new UpdateSelectedSlotC2SPacket(useSlot));
               }

               PendingUpdateManager handler = ((ClientLevelAccessor)mc.world).phantom$getBlockStatePredictionHandler().incrementSequence();

               try {
                  conn.sendPacket(new PlayerInteractBlockC2SPacket(Hand.MAIN_HAND, hit, handler.getSequence()));
               } catch (Throwable var18) {
                  if (handler != null) {
                     try {
                        handler.close();
                     } catch (Throwable var17) {
                        var18.addSuppressed(var17);
                     }
                  }

                  throw var18;
               }

               if (handler != null) {
                  handler.close();
               }

               if (PLACE_SWING) {
                  conn.sendPacket(new HandSwingC2SPacket(Hand.MAIN_HAND));
               }

               if (needSlotSwap) {
                  conn.sendPacket(new UpdateSelectedSlotC2SPacket(originalSlot));
               }
            } finally {
               this.altSwapOut(hotbarSlot, useSlot);
            }

            if (altSwap) {
               this.markSwapSequenceUsed();
            }

            return true;
         }
      }
   }

   public boolean placeCrystalOffhand(BlockPos base, int hotbarSlot, boolean trustBase) {
      OffhandModule offhand = Phantom.MODULE_MANAGER.getModuleByClass(OffhandModule.class);
      if (offhand != null && offhand.shouldDeferForEat()) {
         return false;
      } else {
         if (this.hasPending()) {
            this.flushQueue();
         }

         if (!this.swapSequenceAvailable()) {
            return false;
         } else {
            BlockHitResult hit = this.computeCrystalHit(base, trustBase);
            if (hit == null) {
               return false;
            } else {
               int useSlot = this.altSwapIn(hotbarSlot);
               if (useSlot < 0) {
                  return false;
               } else {
                  try {
                     ClientPlayNetworkHandler conn = mc.getNetworkHandler();
                     int originalSlot = Phantom.SWAP_MANAGER.serverSlot();
                     boolean needSlotSwap = useSlot != originalSlot;
                     if (needSlotSwap) {
                        conn.sendPacket(new UpdateSelectedSlotC2SPacket(useSlot));
                     }

                     conn.sendPacket(new PlayerActionC2SPacket(Action.SWAP_ITEM_WITH_OFFHAND, BlockPos.ORIGIN, Direction.DOWN));

                     try {
                        PendingUpdateManager handler = ((ClientLevelAccessor)mc.world).phantom$getBlockStatePredictionHandler().incrementSequence();

                        try {
                           conn.sendPacket(new PlayerInteractBlockC2SPacket(Hand.OFF_HAND, hit, handler.getSequence()));
                        } catch (Throwable var24) {
                           if (handler != null) {
                              try {
                                 handler.close();
                              } catch (Throwable var23) {
                                 var24.addSuppressed(var23);
                              }
                           }

                           throw var24;
                        }

                        if (handler != null) {
                           handler.close();
                        }

                        if (PLACE_SWING) {
                           conn.sendPacket(new HandSwingC2SPacket(Hand.OFF_HAND));
                        }
                     } finally {
                        conn.sendPacket(new PlayerActionC2SPacket(Action.SWAP_ITEM_WITH_OFFHAND, BlockPos.ORIGIN, Direction.DOWN));
                        if (needSlotSwap) {
                           conn.sendPacket(new UpdateSelectedSlotC2SPacket(originalSlot));
                        }
                     }
                  } finally {
                     this.altSwapOut(hotbarSlot, useSlot);
                  }

                  this.markSwapSequenceUsed();
                  return true;
               }
            }
         }
      }
   }

   public boolean breakThenPlaceCrystalOffhand(int pickaxeSlot, Runnable breakBurst, int crystalSlot, BlockPos crystalBase, boolean trustBase) {
      if (nullCheck()) {
         return false;
      } else if (mc.player.currentScreenHandler.syncId != 0) {
         return false;
      } else if (!InventoryUtil.cursor().isEmpty()) {
         return false;
      } else if (pickaxeSlot < 0 || pickaxeSlot > 8 || crystalSlot < 0 || crystalSlot > 8) {
         return false;
      } else if (pickaxeSlot == crystalSlot) {
         return false;
      } else if (!mc.player.getInventory().getStack(crystalSlot).isOf(Items.END_CRYSTAL)) {
         return false;
      } else {
         OffhandModule offhand = Phantom.MODULE_MANAGER.getModuleByClass(OffhandModule.class);
         if (offhand != null && offhand.shouldDeferForEat()) {
            return false;
         } else if (Phantom.SWAP_MANAGER.isHotbarReserved()) {
            return false;
         } else {
            if (this.hasPending()) {
               this.flushQueue();
            }

            if (!this.swapSequenceAvailable()) {
               return false;
            } else {
               BlockHitResult hit = this.computeCrystalHit(crystalBase, trustBase);
               if (hit == null) {
                  return false;
               } else {
                  ClientPlayNetworkHandler conn = mc.getNetworkHandler();
                  if (conn == null) {
                     return false;
                  } else {
                     int originalSlot = Phantom.SWAP_MANAGER.serverSlot();
                     boolean needSlotSwap = pickaxeSlot != originalSlot;
                     InventoryUtil.swapToOffhand(crystalSlot);
                     if (needSlotSwap) {
                        conn.sendPacket(new UpdateSelectedSlotC2SPacket(pickaxeSlot));
                     }

                     try {
                        if (breakBurst != null) {
                           breakBurst.run();
                        }

                        PendingUpdateManager handler = ((ClientLevelAccessor)mc.world).phantom$getBlockStatePredictionHandler().incrementSequence();

                        try {
                           conn.sendPacket(new PlayerInteractBlockC2SPacket(Hand.OFF_HAND, hit, handler.getSequence()));
                        } catch (Throwable var19) {
                           if (handler != null) {
                              try {
                                 handler.close();
                              } catch (Throwable var18) {
                                 var19.addSuppressed(var18);
                              }
                           }

                           throw var19;
                        }

                        if (handler != null) {
                           handler.close();
                        }
                     } finally {
                        if (needSlotSwap) {
                           conn.sendPacket(new UpdateSelectedSlotC2SPacket(originalSlot));
                        }

                        InventoryUtil.swapToOffhand(crystalSlot);
                     }

                     this.markSwapSequenceUsed();
                     return true;
                  }
               }
            }
         }
      }
   }

   @Nullable
   private BlockHitResult computeCrystalHit(BlockPos base, boolean trustBase) {
      if (!trustBase) {
         BlockState baseState = mc.world.getBlockState(base);
         if (!baseState.isOf(Blocks.OBSIDIAN) && !baseState.isOf(Blocks.BEDROCK)) {
            return null;
         }
      }

      BlockPos airPos = base.up();
      BlockState airState = mc.world.getBlockState(airPos);
      if (airState.isAir() || airState.isOf(Blocks.FIRE) && mc.world.getRegistryKey().equals(World.END)) {
         Vec3d eye = mc.player.getCameraPosVec(1.0F);
         Box checkBox = new Box(airPos);

         for (Entity e : mc.world.getOtherEntities(null, checkBox)) {
            if (!(e instanceof ItemEntity)
               && (!(e instanceof EndCrystalEntity crystalx) || crystalx.age >= 5)
               && (!(e instanceof EndCrystalEntity crystal) || !crystal.getBlockPos().equals(airPos))) {
               return null;
            }
         }

         Vec3d baseCenter = Vec3d.ofCenter(base);
         double dx = eye.x - baseCenter.x;
         double dy = eye.y - baseCenter.y;
         double dz = eye.z - baseCenter.z;
         double absX = Math.abs(dx);
         double absY = Math.abs(dy);
         double absZ = Math.abs(dz);
         Direction clickFace;
         if (absY >= absX && absY >= absZ) {
            clickFace = dy > 0.0 ? Direction.UP : Direction.DOWN;
         } else if (absX >= absZ) {
            clickFace = dx > 0.0 ? Direction.EAST : Direction.WEST;
         } else {
            clickFace = dz > 0.0 ? Direction.SOUTH : Direction.NORTH;
         }

         Vec3d playerPos = mc.player.getEntityPos();
         double offX = Math.max(0.2, Math.min(0.8, playerPos.x - Math.floor(playerPos.x)));
         double offY = Math.max(0.2, Math.min(0.8, playerPos.y - Math.floor(playerPos.y)));
         double offZ = Math.max(0.2, Math.min(0.8, playerPos.z - Math.floor(playerPos.z)));
         Vec3d hitVec = baseCenter;
         switch (clickFace) {
            case UP:
            case DOWN:
               hitVec = baseCenter.add(offX - 0.5, clickFace == Direction.UP ? 0.5 : -0.5, offZ - 0.5);
               break;
            case NORTH:
            case SOUTH:
               hitVec = baseCenter.add(offX - 0.5, offY - 0.5, clickFace == Direction.SOUTH ? 0.5 : -0.5);
               break;
            case EAST:
            case WEST:
               hitVec = baseCenter.add(clickFace == Direction.EAST ? 0.5 : -0.5, offY - 0.5, offZ - 0.5);
         }

         float[] angles = MathUtil.calcAngle(eye, hitVec);
         Box baseBox = new Box(base);
         boolean insideBox = baseBox.contains(eye);
         if (!insideBox) {
            Vec3d look = this.getLookVector(angles[0], angles[1]);
            Vec3d reachEnd = eye.add(look.multiply(6.0));
            if (baseBox.raycast(eye, reachEnd).isEmpty()) {
               return null;
            }
         }

         return new BlockHitResult(hitVec, clickFace, base, false);
      } else {
         return null;
      }
   }

   public boolean placeFireworksAlt(List<BlockPos> poses, Direction face, int hotbarSlot) {
      if (nullCheck()) {
         return false;
      } else if (poses.isEmpty()) {
         return false;
      } else if (this.usingItemAnyTick()) {
         return false;
      } else {
         OffhandModule offhand = Phantom.MODULE_MANAGER.getModuleByClass(OffhandModule.class);
         if (offhand != null && offhand.shouldDeferForEat()) {
            return false;
         } else if (mc.player.currentScreenHandler.syncId != 0) {
            return false;
         } else if (hotbarSlot >= 0 && hotbarSlot <= 35) {
            ItemStack stack = mc.player.getInventory().getStack(hotbarSlot);
            if (stack.isEmpty()) {
               return false;
            } else {
               ClientPlayNetworkHandler conn = mc.getNetworkHandler();
               if (conn == null) {
                  return false;
               } else {
                  int containerSlot = containerSlotOf(hotbarSlot);
                  int sel = InventoryUtil.selected();
                  boolean swapped = hotbarSlot != sel;
                  if (swapped) {
                     InventoryUtil.click(containerSlot, sel, SlotActionType.SWAP);
                  }

                  try {
                     for (BlockPos pos : poses) {
                        BlockPos neighbour = pos.offset(face);
                        Vec3d hitPos = this.getFireworkHitPos(pos, face);
                        Direction hitSide = face.getOpposite();
                        BlockHitResult hit = new BlockHitResult(hitPos, hitSide, neighbour, false);
                        PendingUpdateManager handler = ((ClientLevelAccessor)mc.world).phantom$getBlockStatePredictionHandler().incrementSequence();

                        try {
                           conn.sendPacket(new PlayerInteractBlockC2SPacket(Hand.MAIN_HAND, hit, handler.getSequence()));
                        } catch (Throwable var24) {
                           if (handler != null) {
                              try {
                                 handler.close();
                              } catch (Throwable var23) {
                                 var24.addSuppressed(var23);
                              }
                           }

                           throw var24;
                        }

                        if (handler != null) {
                           handler.close();
                        }
                     }
                  } finally {
                     if (swapped) {
                        InventoryUtil.click(containerSlot, sel, SlotActionType.SWAP);
                     }
                  }

                  return true;
               }
            }
         } else {
            return false;
         }
      }
   }

   private Vec3d getFireworkHitPos(BlockPos pos, Direction face) {
      if (face == Direction.DOWN && mc.player != null) {
         double lean = 0.7;
         Vec3d player = mc.player.getEntityPos();
         double x = (double)pos.getX() + (player.x >= (double)pos.getX() + 0.5 ? 0.30000000000000004 : 0.7);
         double z = (double)pos.getZ() + (player.z >= (double)pos.getZ() + 0.5 ? 0.30000000000000004 : 0.7);
         return new Vec3d(x, (double)pos.getY(), z);
      } else {
         return Vec3d.ofCenter(pos).offset(face, 0.5);
      }
   }

   private Vec3d getLookVector(float yaw, float pitch) {
      float f = (float)Math.cos((double)(-yaw * (float) (Math.PI / 180.0)) - Math.PI);
      float g = (float)Math.sin((double)(-yaw * (float) (Math.PI / 180.0)) - Math.PI);
      float h = -((float)Math.cos((double)(-pitch * (float) (Math.PI / 180.0))));
      float i = (float)Math.sin((double)(-pitch * (float) (Math.PI / 180.0)));
      return new Vec3d((double)(g * h), (double)i, (double)(f * h));
   }

   private static record AdjustedHit(Vec3d hitPos, Direction hitSide) {
   }

   public interface PlacementListener {
      void onBlockUpdate(BlockPos var1, boolean var2);
   }

   private static record PlacementTask(BlockPos pos, @Nullable Direction face, int hotbarSlot) {
   }

   private static record PreparedClick(BlockPos pos, BlockPos neighbour, Vec3d hitPos, Direction hitSide, int hotbarSlot) {
   }
}
