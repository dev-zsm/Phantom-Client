package com.phantom.event.impl.network;

import com.phantom.event.Event;
import com.phantom.event.Stage;
import net.minecraft.entity.Entity;

/** Fired around ClientPlayerInteractionManager.attackEntity: PRE before the attack packet, POST after the client-side hit. */
public class AttackEntityEvent extends Event {
   private final Entity target;
   private final Stage stage;

   public AttackEntityEvent(Entity target, Stage stage) {
      this.target = target;
      this.stage = stage;
   }

   public Entity getTarget() {
      return this.target;
   }

   public Stage getStage() {
      return this.stage;
   }
}
