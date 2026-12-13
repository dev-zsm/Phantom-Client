package com.phantom.manager;

import net.minecraft.network.packet.c2s.play.UpdateSelectedSlotC2SPacket;
import com.phantom.Phantom;
import com.phantom.event.impl.entity.player.TickEvent;
import com.phantom.event.impl.network.PacketEvent;
import com.phantom.event.system.Subscribe;
import com.phantom.features.Feature;
import com.phantom.util.inventory.InventoryUtil;
import com.phantom.util.inventory.ResultType;

public class SwapManager extends Feature {
   private SwapManager.SwapHandle active;
   private SwapManager.SwapHandle suspended;
   private int serverSlot = -1;
   private int heldDesyncTicks = 0;
   private static final int HELD_DESYNC_GRACE = 3;

   public SwapManager() {
   }

   public void init() {
      EVENT_BUS.register(this);
   }

   @Subscribe
   private void onPacketSend(PacketEvent.Send event) {
      if (event.getPacket() instanceof UpdateSelectedSlotC2SPacket pkt) {
         this.serverSlot = pkt.getSelectedSlot();
      }
   }

   @Subscribe
   private void onTick(TickEvent event) {
      if (mc.player == null) {
         this.heldDesyncTicks = 0;
      } else {
         if (this.active == null && this.suspended == null && !mc.player.isUsingItem()) {
            int want = InventoryUtil.selected();
            if (want < 0 || want > 8 || this.serverSlot() == want) {
               this.heldDesyncTicks = 0;
            } else if (++this.heldDesyncTicks >= 3) {
               this.heldDesyncTicks = 0;
               this.restoreHeldSlot("watchdog");
            }
         } else {
            this.heldDesyncTicks = 0;
         }
      }
   }

   private static void log(String msg) {
      Phantom.LOGGER.info("[Swap] {}", msg);
   }

   public int serverSlot() {
      if (mc.player == null) {
         return this.serverSlot;
      } else {
         return this.serverSlot == -1 ? InventoryUtil.selected() : this.serverSlot;
      }
   }

   public boolean submit(SwapRequest req) {
      if (!req.target.found()) {
         return false;
      } else if (req.target.holding()) {
         req.action.accept(req.target);
         return true;
      } else {
         boolean silent = req.silent || req.target.type() == ResultType.INVENTORY;
         SwapManager.SwapHandle h = this.acquire(req.id, req.priority, false, silent);
         if (h == null) {
            return false;
         } else {
            int last = h.originalSlot;

            boolean var8;
            try {
               if (!silent || req.target.type() != ResultType.HOTBAR) {
                  if (silent) {
                     return this.altSwap(req);
                  }

                  boolean swapped = InventoryUtil.swap(req.target);
                  if (swapped) {
                     try {
                        req.action.accept(req.target);
                     } finally {
                        InventoryUtil.swapBack(req.target, last);
                     }

                     return true;
                  }

                  return false;
               }

               int slot = req.target.slot();
               int originalServerSlot = this.serverSlot();
               boolean needSwap = slot != originalServerSlot;
               if (needSwap) {
                  mc.getNetworkHandler().sendPacket(new UpdateSelectedSlotC2SPacket(slot));
               }

               try {
                  req.action.accept(req.target);
               } finally {
                  if (needSwap) {
                     mc.getNetworkHandler().sendPacket(new UpdateSelectedSlotC2SPacket(originalServerSlot));
                  }
               }

               var8 = true;
            } finally {
               if (this.active == h) {
                  this.resumeOrClear();
               }

               h.released = true;
            }

            return var8;
         }
      }
   }

   private boolean altSwap(SwapRequest req) {
      int held = this.serverSlot();
      if (!InventoryUtil.altSwapInto(req.target, held)) {
         return false;
      } else {
         try {
            req.action.accept(req.target);
         } finally {
            InventoryUtil.altSwapInto(req.target, held);
         }

         return true;
      }
   }

   public boolean isHotbarBusy() {
      return this.active != null && !this.active.released && !this.active.lease;
   }

   public boolean isHotbarReserved() {
      return this.active != null && !this.active.released;
   }

   private boolean blockedByActiveHold(String id, int priority) {
      return this.active != null && !this.active.released && !this.active.lease && !this.active.id.equals(id) && this.active.priority >= priority;
   }

   public SwapManager.SwapHandle acquire(String id, int priority) {
      return this.acquire(id, priority, false, false);
   }

   public SwapManager.SwapHandle acquireLease(String id, int priority) {
      return this.acquire(id, priority, true, false);
   }

   private SwapManager.SwapHandle acquire(String id, int priority, boolean lease, boolean altSwap) {
      if (nullCheck()) {
         return null;
      } else if (altSwap) {
         if (this.active != null) {
            log("acquire " + id + "/" + priority + " alt-borrows " + this.active.id + "/" + this.active.priority);
         }

         return new SwapManager.SwapHandle(id, priority, InventoryUtil.selected());
      } else {
         if (this.active != null) {
            if (this.active.priority >= priority) {
               log("acquire DENIED " + id + "/" + priority + " — held by " + this.active.id + "/" + this.active.priority);
               return null;
            }

            if (this.active.lease) {
               this.suspended = this.active;
               log("acquire " + id + "/" + priority + " borrows lease " + this.active.id + "/" + this.active.priority);
            } else {
               log("acquire " + id + "/" + priority + " preempts " + this.active.id + "/" + this.active.priority);
               this.active.released = true;
               if (this.active.onPreempt != null) {
                  this.active.onPreempt.run();
               }
            }
         } else {
            log("acquire " + id + "/" + priority);
         }

         SwapManager.SwapHandle h = new SwapManager.SwapHandle(id, priority, InventoryUtil.selected());
         h.lease = lease;
         this.active = h;
         return h;
      }
   }

   public void release(SwapManager.SwapHandle h) {
      if (h != null && !h.released) {
         h.released = true;
         if (this.suspended == h) {
            this.suspended = null;
         }

         if (this.active == h) {
            log("release " + h.id + "/" + h.priority);
            this.restoreHeldSlot("release:" + h.id);
            this.resumeOrClear();
         }
      }
   }

   private void restoreHeldSlot(String why) {
      if (mc.player != null && mc.getNetworkHandler() != null) {
         int want = InventoryUtil.selected();
         if (want >= 0 && want <= 8) {
            if (this.serverSlot() != want) {
               mc.getNetworkHandler().sendPacket(new UpdateSelectedSlotC2SPacket(want));
               log("restore held slot -> " + want + " (" + why + ")");
            }
         }
      }
   }

   private void resumeOrClear() {
      if (this.suspended != null && !this.suspended.released) {
         this.active = this.suspended;
         this.suspended = null;
         log("resume " + this.active.id + "/" + this.active.priority);
      } else {
         this.suspended = null;
         this.active = null;
      }
   }

   public boolean holdsActive(SwapManager.SwapHandle h) {
      return h != null && this.active == h && !h.released;
   }

   public boolean holds(SwapManager.SwapHandle h) {
      return h != null && !h.released && (this.active == h || this.suspended == h);
   }

   public boolean isBlocked(int priority) {
      return this.active != null && this.active.priority >= priority;
   }

   public boolean isBlockedByOther(String id, int priority) {
      return this.active != null && !this.active.id.equals(id) && this.active.priority >= priority;
   }

   public static final class SwapHandle {
      public final String id;
      public final int priority;
      public final int originalSlot;
      boolean released;
      boolean lease;
      Runnable onPreempt;

      SwapHandle(String id, int priority, int originalSlot) {
         this.id = id;
         this.priority = priority;
         this.originalSlot = originalSlot;
      }

      public boolean isReleased() {
         return this.released;
      }

      public void onPreempt(Runnable r) {
         this.onPreempt = r;
      }
   }
}
