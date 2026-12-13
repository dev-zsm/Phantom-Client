package com.phantom.modules.impl.client;

import com.phantom.Phantom;
import com.phantom.modules.Module;
import com.phantom.settings.BooleanSetting;
import net.minecraft.entity.PlayerLikeEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.SkinTextures;
import net.minecraft.util.AssetInfo;
import net.minecraft.util.Identifier;

/**
 * Client cape (Mio / Future style): an HD phantom cape, with elytra textured to match.
 * Client-side only: you (and optionally your friends) see it, other players don't.
 * Texture: assets/phantom/textures/cape/phantom.png (regenerate with tools/gen_cape.py).
 */
public class CapeModule extends Module {
    private static CapeModule INSTANCE;

    public static final AssetInfo.TextureAsset CAPE = new AssetInfo.TextureAssetInfo(
            Identifier.of(Phantom.MOD_ID, "cape/phantom"), Identifier.of(Phantom.MOD_ID, "textures/cape/phantom.png"));
    /** Vanilla wings, used when "Elytra" is off (otherwise the game would paint the elytra with the cape). */
    private static final AssetInfo.TextureAsset VANILLA_ELYTRA = new AssetInfo.TextureAssetInfo(
            Identifier.ofVanilla("elytra"), Identifier.ofVanilla("textures/entity/equipment/wings/elytra.png"));

    private final BooleanSetting elytra = register(new BooleanSetting("Elytra", "Elytra textured to match the cape", true));
    private final BooleanSetting friends = register(new BooleanSetting("Friends", "Also shows the cape on your friends", false));
    private final BooleanSetting force = register(new BooleanSetting("Force", "Shows the cape even if capes are off in Skin Customization", true));

    public CapeModule() {
        super("Cape", "Phantom client cape with matching elytra", Category.CLIENT);
        INSTANCE = this;
    }

    public static CapeModule getInstance() {
        return INSTANCE;
    }

    /** Whether this player gets the Phantom cape. */
    public static boolean appliesTo(PlayerLikeEntity entity) {
        CapeModule module = INSTANCE;
        if (module == null || !module.isEnabled() || !(entity instanceof PlayerEntity player)) return false;
        if (player == mc.player) return true;
        return module.friends.getValue() && Phantom.FRIEND_MANAGER != null && Phantom.FRIEND_MANAGER.isFriend(player);
    }

    /** The player's skin with the Phantom cape (and elytra) swapped in. */
    public static SkinTextures apply(SkinTextures skin) {
        AssetInfo.TextureAsset wings = INSTANCE.elytra.getValue() ? CAPE
                : skin.elytra() != null ? skin.elytra() : VANILLA_ELYTRA;
        return new SkinTextures(skin.body(), CAPE, wings, skin.model(), skin.secure());
    }

    public static boolean forceVisible() {
        return INSTANCE != null && INSTANCE.force.getValue();
    }
}
