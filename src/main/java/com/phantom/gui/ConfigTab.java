package com.phantom.gui;

import com.phantom.Phantom;
import com.phantom.manager.ConfigManager;
import com.phantom.modules.impl.client.ClickGuiModule;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.math.MathHelper;

import java.util.ArrayList;
import java.util.List;

/** "Config" tab: save the whole client (modules, settings, HUD, theme) under a name and load it back. */
public class ConfigTab {
    private final Ui ui = new Ui("config");
    private final Ui.TextField name = new Ui.TextField();
    private List<String> names = new ArrayList<>();
    private String pendingDelete = "";
    private String status = "";
    private float scroll;
    private boolean fresh = true;

    public void refresh() {
        ConfigManager manager = Phantom.CONFIG_MANAGER;
        names = manager == null ? new ArrayList<>() : manager.listProfiles();
    }

    public void render(DrawContext ctx, int mx, int my, int sw, int sh, boolean click, boolean hold) {
        if (fresh) {
            refresh();
            fresh = false;
        }
        ConfigManager manager = Phantom.CONFIG_MANAGER;
        float s = Component.s();
        float top = GuiScreen.barHeight() + 8 * s;
        float pw = Math.min(260 * s, sw - 20);
        float px = (sw - pw) / 2.0f;
        GuiTheme.fillRound(ctx, px - 4 * s, top - 4 * s, pw + 8 * s, sh - top - 2 * s, 3, 0xCC0B0B12, true, true);
        boolean clip = ClickGuiModule.getInstance().getScaleFactor() == 1.0f;
        if (clip) ctx.enableScissor((int) (px - 4 * s), (int) (top - 4 * s), (int) (px + pw + 4 * s), sh - 4);

        float start = top - scroll;
        ui.begin(ctx, mx, my, click, hold, px, start, pw);
        ui.heading("Configs");
        ui.text("Saves modules, settings, HUD layout and GUI theme.", 0xFF888888);
        ui.field(name, "Config name...");
        if (name.consumeSubmit() || ui.button("Save as \"" + name.text.trim() + "\"")) {
            if (manager != null && manager.saveProfile(name.text)) {
                status = "Saved \"" + name.text.trim() + "\"";
                refresh();
            } else {
                status = "Type a name first (letters, digits, - _ space).";
            }
        }
        ui.space(4);
        ui.heading("Saved configs");
        if (names.isEmpty()) ui.text("No config saved yet.", 0xFF888888);
        for (String config : new ArrayList<>(names)) {
            int act = ui.rowActions(config, "Load", config.equals(pendingDelete) ? "Sure?" : "Delete");
            if (act == 0 && manager != null) {
                status = manager.loadProfile(config) ? "Loaded \"" + config + "\"" : "Could not load \"" + config + "\"";
                pendingDelete = "";
            } else if (act == 1 && manager != null) {
                if (config.equals(pendingDelete)) {
                    manager.deleteProfile(config);
                    pendingDelete = "";
                    status = "Deleted \"" + config + "\"";
                    refresh();
                } else {
                    pendingDelete = config;
                }
            }
        }
        if (!status.isEmpty()) {
            ui.space(4);
            ui.text(status, 0xFF64DC8C);
        }

        float content = ui.y() - start;
        float view = sh - top - 8 * s;
        scroll = MathHelper.clamp(scroll, 0, Math.max(0, content - view));
        if (clip) ctx.disableScissor();
    }

    public boolean isTyping() {
        return name.focused;
    }

    public void keyPressed(int key, int mods) {
        if (key == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE) name.focused = false;
        else name.key(key, mods);
    }

    public void charTyped(char c) {
        name.typeChar(c);
    }

    public void scrolled(double amount) {
        scroll -= (float) amount * 30;
        if (scroll < 0) scroll = 0;
    }
}
