package com.phantom.gui;

import com.google.gson.JsonObject;
import com.phantom.Phantom;
import com.phantom.gui.setting.ColorButton;
import com.phantom.gui.setting.ConfigButton;
import com.phantom.modules.Module;
import com.phantom.util.models.EasingAnimation;
import net.minecraft.client.gui.DrawContext;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** One draggable category column (Hachimi CategoryFrame): drag the header, right click it to fold. */
public class CategoryFrame extends Component {
    private final Module.Category category;
    private final String name;
    private final List<ModuleButton> moduleButtons = new CopyOnWriteArrayList<>();
    private final EasingAnimation categoryAnimation = new EasingAnimation(false, 200.0f);
    private SearchButton searchButton;
    private float off;
    private float inner;
    private float fheight;
    private float px;
    private float py;
    private boolean open;
    private boolean drag;

    public CategoryFrame(Module.Category category, float x, float y) {
        this.category = category;
        this.name = category.getDisplayName();
        this.x = x;
        this.y = y;
        this.width = 105.0f;
        this.height = 15.0f;
        for (Module module : Phantom.MODULE_MANAGER.getModules(category)) moduleButtons.add(new ModuleButton(module, this, x, y));
        if (category == Module.Category.CLIENT) searchButton = new SearchButton(x, y);
        setOpen(true);
    }

    @Override
    public void render(DrawContext context, float mouseX, float mouseY, float delta) {
        float s = s();
        setHeight(textHeight() + 6.0f + GuiTheme.headerPad);
        if (drag) {
            x += GuiScreen.MOUSE_X - px;
            y += GuiScreen.MOUSE_Y - py;
        }
        fheight = 2.0f * s;
        if (searchButton != null) fheight += searchButton.getHeight() + 6.0f * s;
        for (ModuleButton moduleButton : moduleButtons) {
            fheight += moduleButton.getHeight() + s;
            if (moduleButton.getScaledTime() < 0.01f) continue;
            fheight += 3.0f * s * moduleButton.getScaledTime();
            for (ConfigButton<?> configButton : moduleButton.getConfigButtons()) {
                if (!configButton.getConfig().isVisible()) continue;
                fheight += configButton.getHeight() * moduleButton.getScaledTime();
                if (configButton instanceof ColorButton picker && picker.getScaledTime() > 0.01f) {
                    fheight += picker.getPickerHeight() * picker.getScaledTime() * moduleButton.getScaledTime();
                }
            }
        }

        boolean bodyShown = categoryAnimation.getFactor() > 0.01;
        float hh = height * s;
        int r = GuiTheme.radius;
        int accent = GuiTheme.accent(category, 255);
        GuiTheme.fillRound(context, x, y, width * s, hh, r, gui().fixTransparency(GuiTheme.headerColor), true, !bodyShown);
        switch (GuiTheme.accentStyle) {
            case Left -> fill(context, x, y + r / 2.0f, 2.0f * s, hh - r, accent);
            case Top -> fill(context, x + r, y, width * s - 2.0f * r, 2.0f * s, accent);
            case Bottom -> fill(context, x, y + hh - s, width * s, s, accent);
            default -> {
            }
        }
        if (GuiTheme.accentStyle != GuiTheme.AccentStyle.Bottom) {
            fill(context, x, y + hh - s, width * s, s, GuiTheme.accent(category, 80));
        }

        float titleX = x + 6.0f * s;
        if (category == Module.Category.CLIENT) {
            // small Phantom logo on the Client tab, then the title next to it
            float logoSize = 8.0f * s;
            float logoX = x + 5.0f * s;
            float logoY = y + (height * s - logoSize) / 2.0f;
            PhantomLogo.draw(context, logoX, logoY, logoSize);
            titleX = logoX + logoSize + 3.0f * s;
        }
        drawStringScaled(context, name, titleX, y + ((height - textHeight()) / 2.0f + 0.5f) * s, GuiTheme.textColor);

        if (categoryAnimation.getFactor() > 0.01) {
            boolean canScissor = gui().getScaleFactor() == 1.0f;
            float y1 = y;
            if (searchButton != null) y1 += searchButton.getHeight() + 6.0f * s;
            if (canScissor) {
                enableScissor(context, x, y + height * s, x + width * s, y + s * height + fheight * categoryAnimation.getFactor());
            }
            GuiTheme.fillRound(context, x, y + height * s, width * s, fheight, r, gui().fixTransparency(GuiTheme.bodyColor), false, true);
            if (searchButton != null) searchButton.render(context, x + s, y + height * s + 4.0f * s, mouseX, mouseY, delta);
            inner = off = y1 + height * s + s;
            for (ModuleButton moduleButton : moduleButtons) {
                moduleButton.render(context, x + s, inner + s, mouseX, mouseY, delta);
                off += (float) ((moduleButton.getHeight() + s) * categoryAnimation.getFactor());
                inner += moduleButton.getHeight() + s;
            }
            if (canScissor) disableScissor(context);
        }
        if (GuiTheme.outline) {
            float total = hh + (bodyShown ? (float) (fheight * categoryAnimation.getFactor()) : 0.0f);
            GuiTheme.strokeRound(context, x, y, width * s, total, r, GuiTheme.outlineColor);
        }
        px = GuiScreen.MOUSE_X;
        py = GuiScreen.MOUSE_Y;
    }

    @Override
    public void mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 1 && isWithin(mouseX, mouseY)) {
            setOpen(!open);
            gui().playClick();
        }
        if (isOpen()) {
            for (ModuleButton moduleButton : moduleButtons) moduleButton.mouseClicked(mouseX, mouseY, button);
        }
        if (searchButton != null) searchButton.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public void mouseReleased(double mouseX, double mouseY, int button) {
        drag = false;
        if (isOpen()) {
            for (ModuleButton moduleButton : moduleButtons) moduleButton.mouseReleased(mouseX, mouseY, button);
        }
        if (searchButton != null) searchButton.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public void keyPressed(int keyCode, int scanCode, int modifiers) {
        if (isOpen()) {
            for (ModuleButton moduleButton : moduleButtons) moduleButton.keyPressed(keyCode, scanCode, modifiers);
        }
        if (searchButton != null) searchButton.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void charTyped(char character, int modifiers) {
        if (isOpen()) {
            for (ModuleButton moduleButton : moduleButtons) moduleButton.charTyped(character, modifiers);
        }
        if (searchButton != null) searchButton.charTyped(character, modifiers);
    }

    public JsonObject toJson() {
        JsonObject obj = new JsonObject();
        obj.addProperty("x", x);
        obj.addProperty("y", y);
        obj.addProperty("open", open);
        return obj;
    }

    public void fromJson(JsonObject obj) {
        if (obj.has("x") && obj.has("y")) setPos(obj.get("x").getAsFloat(), obj.get("y").getAsFloat());
        if (obj.has("open")) setOpen(obj.get("open").getAsBoolean());
    }

    public void offset(float in) {
        off += in;
        inner += in;
    }

    public Module.Category getCategory() {
        return category;
    }

    public boolean isOpen() {
        return open && categoryAnimation.getFactor() > 0.1;
    }

    public void setOpen(boolean open) {
        this.open = open;
        categoryAnimation.setState(open);
    }

    public float getTotalHeight() {
        return height * s() + fheight;
    }

    public List<ModuleButton> getModuleButtons() {
        return moduleButtons;
    }

    public void setDragging(boolean drag) {
        this.drag = drag;
    }

    public boolean isDragging() {
        return drag;
    }

    public SearchButton getSearchButton() {
        return searchButton;
    }
}
