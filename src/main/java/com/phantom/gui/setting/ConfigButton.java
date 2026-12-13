package com.phantom.gui.setting;

import com.phantom.gui.CategoryFrame;
import com.phantom.gui.Component;
import com.phantom.gui.ModuleButton;
import com.phantom.settings.Setting;
import net.minecraft.client.gui.DrawContext;

/** One setting row under an opened module (Hachimi ConfigButton). */
public abstract class ConfigButton<T> extends Component {
    protected final CategoryFrame frame;
    protected final ModuleButton moduleButton;
    protected final Setting<T> config;

    protected ConfigButton(CategoryFrame frame, ModuleButton moduleButton, Setting<T> config, float x, float y) {
        this.frame = frame;
        this.moduleButton = moduleButton;
        this.config = config;
        this.x = x;
        this.y = y;
        this.width = 99.0f;
        this.height = 13.0f;
    }

    @Override
    public void render(DrawContext context, float mouseX, float mouseY, float delta) {
        render(context, x, y, mouseX, mouseY, delta);
    }

    public abstract void render(DrawContext context, float ix, float iy, float mouseX, float mouseY, float delta);

    public Setting<T> getConfig() {
        return config;
    }

    /** True while this row eats keyboard input (Esc / the GUI key must not close the GUI). */
    public boolean isCapturingKeys() {
        return false;
    }

    /** Called when the module's settings fold away. */
    public void endTyping() {
    }

    protected float rowHeight() {
        return textHeight() + 4.0f;
    }

    /** Text y for a row of the default height (vanilla glyphs are 7 px tall). */
    protected float textY(float iy) {
        return iy + 3.0f * s();
    }

    protected static int hoverFill(int hoverAlpha) {
        return new java.awt.Color(hoverAlpha, hoverAlpha, hoverAlpha, hoverAlpha).getRGB();
    }
}
