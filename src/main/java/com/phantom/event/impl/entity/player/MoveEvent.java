package com.phantom.event.impl.entity.player;

import com.phantom.event.Event;
import net.minecraft.util.math.Vec3d;

/** The local player's own movement for this tick (MovementType.SELF), editable before it is applied. */
public class MoveEvent extends Event {
   private double x;
   private double y;
   private double z;

   public MoveEvent(Vec3d movement) {
      this.x = movement.x;
      this.y = movement.y;
      this.z = movement.z;
   }

   public double getX() {
      return this.x;
   }

   public double getY() {
      return this.y;
   }

   public double getZ() {
      return this.z;
   }

   public void setX(double x) {
      this.x = x;
   }

   public void setY(double y) {
      this.y = y;
   }

   public void setZ(double z) {
      this.z = z;
   }

   public Vec3d getMovement() {
      return new Vec3d(this.x, this.y, this.z);
   }
}
