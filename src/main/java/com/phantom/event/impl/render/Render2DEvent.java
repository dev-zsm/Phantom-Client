package com.phantom.event.impl.render;

import net.minecraft.client.gui.DrawContext;
import com.phantom.event.Event;

public class Render2DEvent extends Event {
   private final DrawContext context;
   private final float delta;

   public Render2DEvent(DrawContext context, float delta) {
      this.context = context;
      this.delta = delta;
   }

   public DrawContext getContext() {
      return this.context;
   }

   public float getDelta() {
      return this.delta;
   }
}
