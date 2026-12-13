package com.phantom.event.impl.network;

import net.minecraft.network.packet.Packet;
import com.phantom.event.Event;

public abstract class PacketEvent extends Event {
   private final Packet<?> packet;

   public PacketEvent(Packet<?> packet) {
      this.packet = packet;
   }

   public Packet<?> getPacket() {
      return this.packet;
   }

   public static class Receive extends PacketEvent {
      public Receive(Packet<?> packet) {
         super(packet);
      }
   }

   public static class Send extends PacketEvent {
      public Send(Packet<?> packet) {
         super(packet);
      }
   }

   /** Posted right after a packet really went out (Send was not cancelled). Cancelling it does nothing. */
   public static class Sent extends PacketEvent {
      public Sent(Packet<?> packet) {
         super(packet);
      }
   }

   /** While true, outgoing packets skip PacketEvent.Send (see {@link #sendSilently}). */
   private static boolean silent;

   public static boolean isSilent() {
      return silent;
   }

   /** Sends a packet without posting PacketEvent.Send for it (Sent is still posted). */
   public static void sendSilently(Packet<?> packet) {
      var handler = net.minecraft.client.MinecraftClient.getInstance().getNetworkHandler();
      if (handler == null) return;
      boolean was = silent;
      silent = true;
      try {
         handler.getConnection().send(packet);
      } finally {
         silent = was;
      }
   }
}
