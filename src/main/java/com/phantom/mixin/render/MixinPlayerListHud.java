package com.phantom.mixin.render;

import com.phantom.gui.PhantomLogo;
import com.phantom.modules.impl.client.IrcModule;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.hud.PlayerListHud;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Draws the Phantom ghost logo next to the nickname of every player in the Tab list who is also
 * connected to the Phantom IRC channel (see {@link IrcModule}).
 * <p>
 * Vanilla lays out one row at a time and then calls
 * {@code renderLatencyIcon(context, columnWidth, columnLeft, rowY, entry)} exactly once per
 * player, right after the name has been drawn. Hooking the tail of that call gives us the entry
 * together with the row geometry, without re-implementing (or disturbing) the layout.
 */
@Mixin(PlayerListHud.class)
public class MixinPlayerListHud {

    @Inject(method = "renderLatencyIcon", at = @At("TAIL"))
    private void phantom$drawLogo(DrawContext context, int columnWidth, int columnLeft, int rowY,
                                  PlayerListEntry entry, CallbackInfo ci) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc == null || entry == null || mc.getNetworkHandler() == null) return;

        String username = entry.getProfile().name();
        if (username == null || !IrcModule.isPhantomUser(username)) return;

        // Size/gap of the logo drawn inside the 8 px tall row.
        int logoSize = 8;
        int gap = 4;

        // Vanilla only shifts the name 9 px to the right when the head icon is drawn, which it
        // does when the connection is encrypted (online-mode server) or in single player.
        boolean head = mc.isInSingleplayer() || mc.getNetworkHandler().getConnection().isEncrypted();
        Text name = ((PlayerListHud) (Object) this).getPlayerName(entry);
        int nameX = columnLeft + (head ? 9 : 0);
        int logoX = nameX + mc.textRenderer.getWidth(name) + gap;

        // Never draw on top of the latency icon at the right edge of the column.
        if (logoX + logoSize > columnLeft + columnWidth - 13) return;

        PhantomLogo.draw(context, logoX, rowY, logoSize);
    }
}
