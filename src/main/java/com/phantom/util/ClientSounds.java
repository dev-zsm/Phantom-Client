package com.phantom.util;

import com.phantom.util.traits.Util;
import net.minecraft.sound.SoundEvent;
import net.minecraft.sound.SoundEvents;

/** Vanilla sounds the render modules can play locally (Mio shipped its own sound files). */
public final class ClientSounds implements Util {
    public enum Sound {
        DING("Ding"), CLICK("Click"), BELL("Bell"), CHIME("Chime"), PLING("Pling"), HIT("Hit"), ANVIL("Anvil");

        private final String name;

        Sound(String name) { this.name = name; }

        @Override
        public String toString() { return name; }

        public SoundEvent event() {
            return switch (this) {
                case DING -> SoundEvents.ENTITY_EXPERIENCE_ORB_PICKUP;
                case CLICK -> SoundEvents.UI_BUTTON_CLICK.value();
                case BELL -> SoundEvents.BLOCK_NOTE_BLOCK_BELL.value();
                case CHIME -> SoundEvents.BLOCK_NOTE_BLOCK_CHIME.value();
                case PLING -> SoundEvents.BLOCK_NOTE_BLOCK_PLING.value();
                case HIT -> SoundEvents.ENTITY_ARROW_HIT_PLAYER;
                case ANVIL -> SoundEvents.BLOCK_ANVIL_LAND;
            };
        }
    }

    private ClientSounds() {
    }

    public static void play(Sound sound, float volume) {
        if (mc.player != null) mc.player.playSound(sound.event(), volume, 1.0F);
    }
}
