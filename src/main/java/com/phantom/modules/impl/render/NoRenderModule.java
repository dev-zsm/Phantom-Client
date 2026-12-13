package com.phantom.modules.impl.render;

import com.phantom.modules.Module;
import com.phantom.settings.Setting;
import com.phantom.util.RegistryLists;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.effect.StatusEffect;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.particle.ParticleType;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.Registries;
import net.minecraft.registry.entry.RegistryEntry;

/** NoRender (Mio): removes the annoying stuff from your screen. The checks are read by the render mixins. */
public class NoRenderModule extends Module {
    public static NoRenderModule INSTANCE;

    public enum Selection { BLACKLIST, WHITELIST }

    private final Setting<Boolean> hurtCam = bool("HurtCam", true).setPage("Self");
    private final Setting<Boolean> potions = bool("Potions", false).setPage("Self");
    private final Setting<Boolean> darkness = bool("Darkness", true).setPage("Self");
    private final Setting<Boolean> blindness = bool("Blindness", true).setPage("Self");
    private final Setting<Boolean> totemOverlay = bool("TotemOverlay", false).setPage("Self");
    private final Setting<Boolean> hands = bool("Hands", false).setPage("Self");
    private final Setting<Boolean> fire = bool("Fire", true).setPage("Self");
    private final Setting<Boolean> tint = bool("Tint", false).setPage("Self");
    private final Setting<Boolean> tutorialToast = bool("TutorialToast", true).setPage("UI");
    private final Setting<Boolean> unsecureServer = bool("UnsecureServer", true).setPage("UI");
    private final Setting<Boolean> bossBars = bool("BossBars", false).setPage("UI");
    private final Setting<Boolean> scoreBoard = bool("ScoreBoard", false).setPage("UI");
    private final Setting<Boolean> heldTooltips = bool("HeldTooltips", false).setPage("UI");
    private final Setting<Boolean> explosions = bool("Explosions", false).setPage("World");
    private final Setting<Boolean> worldBorder = bool("WorldBorder", false).setPage("World");
    private final Setting<Boolean> fog = bool("Fog", false).setPage("World");
    private final Setting<Boolean> sky = bool("Sky", false).setPage("World");
    private final Setting<Boolean> noBlockBreaking = bool("NoBlockBreaking", false).setPage("World");
    private final Setting<Boolean> particles = bool("Particles", false).setPage("World");
    private final Setting<String> particleTypes = str("ParticleTypes", "campfire_cosy_smoke, campfire_signal_smoke").setPage("World");
    private final Setting<Selection> particleSelection = mode("ParticleSelection", Selection.BLACKLIST).setPage("World");
    private final Setting<Boolean> hurt = bool("Hurt", false).setPage("Entities");
    private final Setting<Boolean> nameTags = bool("NameTags", false).setPage("Entities");
    private final Setting<Boolean> armor = bool("Armor", false).setPage("Entities");
    private final Setting<Boolean> wardens = bool("Wardens", false).setPage("Entities");
    private final Setting<Integer> wardenDistance = num("WardenDistance", 16, 0, 64).setPage("Entities");
    private final Setting<Boolean> entities = bool("Entities", false).setPage("Entities");
    private final Setting<String> entityTypes = str("EntityTypes", "item_frame, glow_item_frame").setPage("Entities");
    private final Setting<Selection> entitySelection = mode("EntitySelection", Selection.BLACKLIST).setPage("Entities");

    private final RegistryLists.Cached<ParticleType<?>> particleList = new RegistryLists.Cached<>(Registries.PARTICLE_TYPE);
    private final RegistryLists.Cached<EntityType<?>> entityList = new RegistryLists.Cached<>(Registries.ENTITY_TYPE);

    public NoRenderModule() {
        super("NoRender", "Removes the annoying stuff from your screen.", Category.RENDER);
        INSTANCE = this;
        particleTypes.setVisibility(v -> particles.getValue());
        particleSelection.setVisibility(v -> particles.getValue());
        wardenDistance.setVisibility(v -> wardens.getValue());
        entityTypes.setVisibility(v -> entities.getValue());
        entitySelection.setVisibility(v -> entities.getValue());
    }

    public static boolean on() {
        return INSTANCE != null && INSTANCE.isEnabled();
    }

    public boolean hurtCam() { return hurtCam.getValue(); }
    public boolean totemOverlay() { return totemOverlay.getValue(); }
    public boolean hands() { return hands.getValue(); }
    public boolean fire() { return fire.getValue(); }
    public boolean tint() { return tint.getValue(); }
    public boolean tutorialToast() { return tutorialToast.getValue(); }
    public boolean unsecureServer() { return unsecureServer.getValue(); }
    public boolean bossBars() { return bossBars.getValue(); }
    public boolean scoreBoard() { return scoreBoard.getValue(); }
    public boolean heldTooltips() { return heldTooltips.getValue(); }
    public boolean worldBorder() { return worldBorder.getValue(); }
    public boolean fog() { return fog.getValue(); }
    public boolean sky() { return sky.getValue(); }
    public boolean blockBreaking() { return noBlockBreaking.getValue(); }
    public boolean hurt() { return hurt.getValue(); }
    public boolean nameTags() { return nameTags.getValue(); }
    public boolean armor() { return armor.getValue(); }

    /** Fog / darkening from this effect is skipped. */
    public boolean hidesEffect(RegistryEntry<StatusEffect> effect) {
        return effect == StatusEffects.BLINDNESS && blindness.getValue() || effect == StatusEffects.DARKNESS && darkness.getValue();
    }

    public boolean hidesParticle(ParticleType<?> type) {
        if (explosions.getValue() && (type == ParticleTypes.EXPLOSION || type == ParticleTypes.EXPLOSION_EMITTER)) return true;
        if (potions.getValue() && (type == ParticleTypes.ENTITY_EFFECT || type == ParticleTypes.EFFECT || type == ParticleTypes.INSTANT_EFFECT)) return true;
        if (!particles.getValue()) return false;
        boolean listed = particleList.get(particleTypes.getValue()).contains(type);
        return particleSelection.getValue() == Selection.BLACKLIST == listed;
    }

    public boolean hidesEntity(Entity entity) {
        if (entity == mc.player) return false;
        if (wardens.getValue() && entity.getType() == EntityType.WARDEN && mc.player != null
                && mc.player.distanceTo(entity) > wardenDistance.getValue()) return true;
        if (!entities.getValue()) return false;
        boolean listed = entityList.get(entityTypes.getValue()).contains(entity.getType());
        return entitySelection.getValue() == Selection.BLACKLIST == listed;
    }
}
