package com.phantom.addon.christmasgift;

import com.phantom.addon.christmasgift.modules.mace.MaceFlightController;
import com.phantom.addon.christmasgift.util.GameLeftEvent;
import com.phantom.addon.christmasgift.util.GameTimer;
import com.phantom.util.traits.Util;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Christmas Gift (crabs3 &amp; victor, CC0, https://gitlab.com/victor3423/christmas-gift), ported from a Meteor addon
 * into Phantom: TridentFly and Disabler (Movement), MaceKill (Combat). The modules are registered by the
 * ModuleManager; this sets up what Meteor gave them for free (the always-on mace packet tracker, GameLeftEvent).
 * Every module expects ViaFabricPlus set to 1.20.5.
 */
public final class ChristmasGiftAddon {
    public static final Logger LOG = LoggerFactory.getLogger("Phantom/ChristmasGift");

    private ChristmasGiftAddon() {
    }

    public static void init() {
        MaceFlightController.init();
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            GameTimer.reset();
            Util.EVENT_BUS.post(new GameLeftEvent());
        });
    }
}
