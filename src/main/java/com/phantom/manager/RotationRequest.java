package com.phantom.manager;

import java.util.function.Supplier;

public class RotationRequest {
   public final String id;
   public final int priority;
   public final RotationRequest.Mode mode;
   public final boolean sticky;
   public final boolean noJitter;
   // SILENT rotations send an extra move packet to put our aim on the server before a hit.
   // Continuous steering (e.g. FakeFly, every tick) sets this false so it does not spam move
   // packets while flying - the normal movement packet already carries the look to the server.
   public boolean syncPacket = true;
   private final boolean dynamic;
   private final Supplier<Float> yawSupplier;
   private final Supplier<Float> pitchSupplier;
   public float targetYaw;
   public float targetPitch;

   public RotationRequest(String id, int priority, float yaw, float pitch, RotationRequest.Mode mode) {
      this(id, priority, yaw, pitch, mode, false);
   }

   public RotationRequest(String id, int priority, float yaw, float pitch, RotationRequest.Mode mode, boolean sticky) {
      this(id, priority, yaw, pitch, mode, sticky, false);
   }

   public RotationRequest(String id, int priority, float yaw, float pitch, RotationRequest.Mode mode, boolean sticky, boolean noJitter) {
      this.id = id;
      this.priority = priority;
      this.mode = mode;
      this.sticky = sticky;
      this.noJitter = noJitter;
      this.dynamic = false;
      this.targetYaw = yaw;
      this.targetPitch = pitch;
      this.yawSupplier = null;
      this.pitchSupplier = null;
   }

   public RotationRequest(String id, int priority, float yaw, float pitch) {
      this(id, priority, yaw, pitch, RotationRequest.Mode.MOTION);
   }

   public RotationRequest(String id, int priority, Supplier<Float> yawSupplier, Supplier<Float> pitchSupplier, RotationRequest.Mode mode) {
      this.id = id;
      this.priority = priority;
      this.mode = mode;
      this.sticky = false;
      this.noJitter = false;
      this.dynamic = true;
      this.yawSupplier = yawSupplier;
      this.pitchSupplier = pitchSupplier;
      this.updateTarget();
   }

   public boolean shouldUpdate() {
      return this.dynamic;
   }

   public void updateTarget() {
      if (this.dynamic && this.yawSupplier != null && this.pitchSupplier != null) {
         this.targetYaw = this.yawSupplier.get();
         this.targetPitch = this.pitchSupplier.get();
      }
   }

   @Override
   public boolean equals(Object o) {
      if (o instanceof RotationRequest other && this.id.equals(other.id)) {
         return true;
      }

      return false;
   }

   @Override
   public int hashCode() {
      return this.id.hashCode();
   }

   public static enum Mode {
      MOTION,
      SILENT;

      private Mode() {
      }
   }
}
