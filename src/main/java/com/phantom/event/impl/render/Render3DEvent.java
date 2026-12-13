package com.phantom.event.impl.render;

import net.minecraft.client.util.math.MatrixStack;
import com.phantom.event.Event;

public class Render3DEvent extends Event {
   private final MatrixStack matrix;
   private final float delta;

   public Render3DEvent(MatrixStack matrix, float delta) {
      this.matrix = matrix;
      this.delta = delta;
   }

   public MatrixStack getMatrix() {
      return this.matrix;
   }

   public float getDelta() {
      return this.delta;
   }
}
