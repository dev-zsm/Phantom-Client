package com.phantom.gui.setting;

import com.phantom.gui.CategoryFrame;
import com.phantom.gui.ModuleButton;
import com.phantom.gui.RegistryListScreen;
import com.phantom.settings.RegistrySetSetting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;

import java.util.Set;

/** List row (blocks / entities / items): shows how many are picked, click opens the list editor. */
@SuppressWarnings({"rawtypes", "unchecked"})
public class RegistryListButton extends ConfigButton<Set<Object>> {
    private final RegistrySetSetting setting;

    public RegistryListButton(CategoryFrame frame, ModuleButton moduleButton, RegistrySetSetting setting, float x, float y) {
        super(frame, moduleButton, setting, x, y);
        this.setting = setting;
    }

    @Override
    public void render(DrawContext context, float ix, float iy, float mouseX, float mouseY, float delta) {
        setHeight(rowHeight());
        x = ix;
        y = iy;
        int hoverAlpha = updateHover(mouseX, mouseY);
        rect(context, hoverFill(hoverAlpha));
        String name = config.getName();
        drawStringScaled(context, name, ix + 2.0f * s(), textY(iy), -1);
        drawStringScaled(context, " " + ((Set<?>) setting.getValue()).size() + " ›", ix + 2.0f * s() + textWidth(name) * s(), textY(iy), gui().getColor(255));
    }

    @Override
    public void mouseClicked(double mouseX, double mouseY, int button) {
        if (isWithin(mouseX, mouseY) && (button == 0 || button == 1)) {
            MinecraftClient mc = MinecraftClient.getInstance();
            mc.setScreen(new RegistryListScreen<>(mc.currentScreen, setting));
            gui().playClick();
        }
    }
}
