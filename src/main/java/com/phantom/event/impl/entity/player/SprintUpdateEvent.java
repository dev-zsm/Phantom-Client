package com.phantom.event.impl.entity.player;

import com.phantom.event.Event;

/** Fired in tickMovement after vanilla's sprint start/stop logic, right before the player travels. */
public class SprintUpdateEvent extends Event {
   public SprintUpdateEvent() {
   }
}
