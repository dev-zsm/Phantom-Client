package com.phantom.modules.impl.render;

import net.minecraft.entity.Entity;
import net.minecraft.entity.mob.Monster;
import net.minecraft.entity.mob.WaterCreatureEntity;
import net.minecraft.entity.mob.AmbientEntity;
import net.minecraft.entity.passive.PassiveEntity;

/** Entity groups the visuals target (Hachimi BoxEntityUtils). */
public final class EntityKinds {
    private EntityKinds() {
    }

    public static boolean isMonster(Entity entity) {
        return entity instanceof Monster;
    }

    public static boolean isAnimal(Entity entity) {
        return entity instanceof PassiveEntity || entity instanceof WaterCreatureEntity || entity instanceof AmbientEntity;
    }
}
