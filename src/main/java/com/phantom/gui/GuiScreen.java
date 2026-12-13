package com.phantom.gui;

import com.google.gson.JsonObject;
import com.phantom.Phantom;
import com.phantom.gui.setting.ConfigButton;
import com.phantom.modules.Module;
import com.phantom.modules.impl.client.ClickGuiModule;
import com.phantom.util.models.EasingAnimation;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.input.CharInput;
import net.minecraft.client.input.KeyInput;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;

import java.awt.Color;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The ClickGUI, ported from Hachimi 2.0 (Shoreline style): draggable category columns, accent-filled modules,
 * settings unfolding under them, search box, descriptions on hover, open animation.
 * One instance is kept so folds / scroll survive closing; column positions are saved in config.json.
 */
public class GuiScreen extends Screen {
    public static int MOUSE_X;
    public static int MOUSE_Y;
    public static boolean MOUSE_LEFT_CLICK;
    public static boolean MOUSE_LEFT_HOLD;
    public static boolean MOUSE_RIGHT_CLICK;
    public static boolean MOUSE_RIGHT_HOLD;

    private static GuiScreen instance;
    private static float instanceScale;
    /** Column layout read from config.json before the GUI was first built. */
    private static JsonObject pendingLayout;

    /** The top tabs (Meteor style). The selected one is kept while the GUI is closed. */
    public enum Tab {
        MODULES("Modules"), HUD("HUD"), CONFIG("Config"), FRIENDS("Friends"), GUI("GUI");

        final String label;

        Tab(String label) {
            this.label = label;
        }
    }

    public static Tab current = Tab.MODULES;

    private final List<CategoryFrame> frames = new CopyOnWriteArrayList<>();
    private final FriendsFrame friendsFrame;
    private final HudTab hudTab = new HudTab(this);
    private final ConfigTab configTab = new ConfigTab();
    private final ThemeTab themeTab = new ThemeTab();
    private Tab shown;
    /** Screen to go back to when the GUI closes (the title screen when opened from the main menu, else null). */
    private Screen parent;
    private final EasingAnimation descriptionAnimation = new EasingAnimation(false, 200.0f, EasingAnimation.Easing.LINEAR);
    private String text = "";
    private boolean shouldCloseOnEsc = true;

    private GuiScreen() {
        super(Text.literal("ClickGui"));
        float x = 15.0f;
        for (Module.Category category : Module.Category.values()) {
            CategoryFrame frame = new CategoryFrame(category, x, 30.0f);
            frames.add(frame);
            x += frame.getWidth() + 2.0f * ClickGuiModule.SCALE;
        }
        friendsFrame = new FriendsFrame(x, 30.0f);
        if (pendingLayout != null) applyLayout(pendingLayout);
    }

    /** The GUI, rebuilt when the scale setting changed (the layout is kept). */
    public static GuiScreen get(float scale) {
        if (instance == null || instanceScale != scale) {
            if (instance != null) pendingLayout = instance.layoutJson();
            instanceScale = scale;
            instance = new GuiScreen();
        }
        return instance;
    }

    public static float barHeight() {
        return (Component.textHeight() + 7.0f) * Component.s();
    }

    public Screen getParentScreen() {
        return parent;
    }

    /** Sets the screen to return to on close (null = back to the game). */
    public void setParent(Screen parent) {
        this.parent = parent;
    }

    @Override
    public void close() {
        MinecraftClient.getInstance().setScreen(parent);
    }

    // ------------------------------------------------------------------ layout persistence (ConfigManager)
    public static JsonObject saveLayout() {
        return instance != null ? instance.layoutJson() : pendingLayout;
    }

    public static void loadLayout(JsonObject layout) {
        pendingLayout = layout;
        if (instance != null) instance.applyLayout(layout);
    }

    private JsonObject layoutJson() {
        JsonObject out = new JsonObject();
        for (CategoryFrame frame : frames) out.add(frame.getCategory().name(), frame.toJson());
        out.add("FRIENDS", friendsFrame.toJson());
        return out;
    }

    private void applyLayout(JsonObject layout) {
        for (CategoryFrame frame : frames) {
            if (layout.get(frame.getCategory().name()) instanceof JsonObject saved) frame.fromJson(saved);
        }
        if (layout.get("FRIENDS") instanceof JsonObject saved) friendsFrame.fromJson(saved);
        for (CategoryFrame frame : frames) if (frame.getY() < 24.0f) frame.setPos(frame.getX(), 30.0f);
    }

    // ------------------------------------------------------------------ render
    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        ClickGuiModule gui = ClickGuiModule.getInstance();
        // opened from the main menu: draw the title screen behind the GUI
        if (parent != null) parent.render(context, -1, -1, delta);
        Component.fill(context, 0, 0, width, height, gui.fixTransparency(current == Tab.HUD ? 0x40000000 : GuiTheme.dimColor));

        // a click on the tab bar selects a tab and is not seen by the tab content
        if (MOUSE_LEFT_CLICK && mouseY < barHeight()) {
            Tab picked = tabAt(mouseX);
            if (picked != null) current = picked;
            MOUSE_LEFT_CLICK = false;
        }

        float progress = gui.getScaleFactor();
        boolean scaled = progress != 1.0f;
        if (scaled) {
            float factor = 0.8f + progress * 0.2f;
            context.getMatrices().pushMatrix();
            context.getMatrices().translate(width / 2.0f, height / 2.0f);
            context.getMatrices().scale(factor, factor);
            context.getMatrices().translate(-width / 2.0f, -height / 2.0f);
        }

        boolean hovering = false;
        switch (current) {
            case MODULES -> hovering = renderModules(context, mouseX, mouseY, delta);
            case FRIENDS -> {
                if (shown != Tab.FRIENDS) friendsFrame.setPos((width - friendsFrame.getWidth()) / 2.0f, barHeight() + 14.0f);
                if (friendsFrame.isWithin(mouseX, mouseY) && MOUSE_LEFT_CLICK && !friendsFrame.isDragging()) friendsFrame.setDragging(true);
                friendsFrame.render(context, mouseX, mouseY, delta);
            }
            case HUD -> hudTab.render(context, mouseX, mouseY, width, height, MOUSE_LEFT_CLICK, MOUSE_LEFT_HOLD);
            case CONFIG -> configTab.render(context, mouseX, mouseY, width, height, MOUSE_LEFT_CLICK, MOUSE_LEFT_HOLD);
            case GUI -> themeTab.render(context, mouseX, mouseY, width, height, MOUSE_LEFT_CLICK, MOUSE_LEFT_HOLD);
        }
        if (shown == Tab.CONFIG && current != Tab.CONFIG) configTab.refresh();
        shown = current;
        if (scaled) context.getMatrices().popMatrix();

        renderTabBar(context, mouseX, mouseY);

        if (gui.getDescriptions() && current == Tab.MODULES) {
            descriptionAnimation.setState(hovering);
            double factor = descriptionAnimation.getFactor();
            if (factor > 0.01 && text != null && !text.isEmpty()) {
                int hoverAlpha = (int) (60.0 * factor);
                Component.fill(context, mouseX + 10.0f, mouseY - 8.0f, Component.textWidth(text) + 4.0f, Component.textHeight() + 2.0f,
                        gui.fixTransparency(new Color(0, 0, 0, 50 + hoverAlpha).getRGB()));
                Component.drawText(context, text, mouseX + 12.0f, mouseY - 7.0f, ((int) (255 * factor) << 24) | 0xFFFFFF);
            }
        }
        MOUSE_LEFT_CLICK = false;
        MOUSE_RIGHT_CLICK = false;
        MOUSE_X = mouseX;
        MOUSE_Y = mouseY;
    }

    /** The category columns. Returns whether a module / setting description is being hovered. */
    private boolean renderModules(DrawContext context, int mouseX, int mouseY, float delta) {
        boolean hovering = false;
        for (CategoryFrame frame : frames) {
            if (frame.isWithin(mouseX, mouseY) && MOUSE_LEFT_CLICK && noFrameDragging()) frame.setDragging(true);
            frame.render(context, mouseX, mouseY, delta);
            if (hovering) continue;
            for (ModuleButton moduleButton : frame.getModuleButtons()) {
                if (moduleButton.isWithin(mouseX, mouseY)) {
                    text = moduleButton.getModule().getDescription();
                    hovering = text != null && !text.isEmpty();
                    break;
                }
                if (!moduleButton.isOpen()) continue;
                for (ConfigButton<?> configButton : moduleButton.getConfigButtons()) {
                    if (configButton.getConfig().isVisible() && configButton.isWithin(mouseX, mouseY)) {
                        text = configButton.getConfig().getDescription();
                        hovering = text != null && !text.isEmpty();
                        break;
                    }
                }
                if (hovering) break;
            }
        }
        return hovering;
    }

    private Tab tabAt(float mouseX) {
        float s = Component.s();
        float x = tabsStart();
        for (Tab tab : Tab.values()) {
            float tw = Component.textWidth(tab.label) * s + 18.0f * s;
            if (mouseX >= x && mouseX < x + tw) return tab;
            x += tw;
        }
        return null;
    }

    private float tabsStart() {
        float s = Component.s();
        float total = 0.0f;
        for (Tab tab : Tab.values()) total += Component.textWidth(tab.label) * s + 18.0f * s;
        return (width - total) / 2.0f;
    }

    private void renderTabBar(DrawContext context, int mouseX, int mouseY) {
        float s = Component.s();
        float bh = barHeight();
        Component.fill(context, 0, 0, width, bh, 0xF2101018);
        Component.fill(context, 0, bh - s, width, s, GuiTheme.accent(null, 140));
        float logo = bh - 6.0f * s;
        PhantomLogo.draw(context, 6.0f * s, 3.0f * s, logo);
        Component.drawText(context, "Phantom", 6.0f * s + logo + 4.0f * s, (bh - Component.textHeight() * s) / 2.0f, GuiTheme.textColor);
        float x = tabsStart();
        for (Tab tab : Tab.values()) {
            float tw = Component.textWidth(tab.label) * s + 18.0f * s;
            boolean selected = tab == current;
            boolean hover = Component.isMouseOver(mouseX, mouseY, x, 0, tw, bh);
            if (selected) Component.fill(context, x, 0, tw, bh - s, GuiTheme.accent(null, 70));
            else if (hover) Component.fill(context, x, 0, tw, bh - s, 0x25FFFFFF);
            if (selected) Component.fill(context, x, bh - 2.0f * s, tw, 2.0f * s, GuiTheme.accent(null, 255));
            Component.drawText(context, tab.label, x + 9.0f * s, (bh - Component.textHeight() * s) / 2.0f, selected ? GuiTheme.textColor : 0xFFAAAAAA);
            x += tw;
        }
    }

    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
        // the dim is drawn in render(); the world stays visible like in Hachimi
    }

    private boolean noFrameDragging() {
        for (CategoryFrame frame : frames) if (frame.isDragging()) return false;
        return !friendsFrame.isDragging();
    }

    // ------------------------------------------------------------------ input
    @Override
    public boolean mouseClicked(Click click, boolean doubled) {
        int button = click.button();
        if (button == 0) {
            MOUSE_LEFT_CLICK = true;
            MOUSE_LEFT_HOLD = true;
        } else if (button == 1) {
            MOUSE_RIGHT_CLICK = true;
            MOUSE_RIGHT_HOLD = true;
        }
        if (click.y() < barHeight()) return true;
        if (current == Tab.MODULES) {
            for (CategoryFrame frame : frames) frame.mouseClicked(click.x(), click.y(), button);
        } else if (current == Tab.FRIENDS) {
            friendsFrame.mouseClicked(click.x(), click.y(), button);
        }
        return true;
    }

    @Override
    public boolean mouseReleased(Click click) {
        int button = click.button();
        if (button == 0) MOUSE_LEFT_HOLD = false;
        else if (button == 1) MOUSE_RIGHT_HOLD = false;
        for (CategoryFrame frame : frames) frame.mouseReleased(click.x(), click.y(), button);
        friendsFrame.mouseReleased(click.x(), click.y(), button);
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        float minY = barHeight() + 6.0f;
        switch (current) {
            case FRIENDS -> {
                if (friendsFrame.mouseScrolled(mouseX, mouseY, verticalAmount)) return true;
                float friendsY = (float) (friendsFrame.getY() + verticalAmount * ClickGuiModule.getInstance().getScrollSpeed());
                friendsY = MathHelper.clamp(friendsY, -(friendsFrame.getTotalHeight() - 10.0f), Math.max(minY, friendsFrame.getY()));
                friendsFrame.setPos(friendsFrame.getX(), friendsY);
            }
            case MODULES -> {
                for (CategoryFrame frame : frames) {
                    float scrolledY = (float) (frame.getY() + verticalAmount * ClickGuiModule.getInstance().getScrollSpeed());
                    scrolledY = MathHelper.clamp(scrolledY, -(frame.getTotalHeight() - 10.0f), Math.max(minY, frame.getY()));
                    frame.setPos(frame.getX(), scrolledY);
                }
            }
            case HUD -> hudTab.scrolled(verticalAmount);
            case CONFIG -> configTab.scrolled(verticalAmount);
            case GUI -> themeTab.scrolled(verticalAmount);
        }
        return true;
    }

    @Override
    public boolean keyPressed(KeyInput input) {
        int keyCode = input.key();
        shouldCloseOnEsc = !isCapturingKeys();
        switch (current) {
            case MODULES -> {
                for (CategoryFrame frame : frames) frame.keyPressed(keyCode, input.scancode(), input.modifiers());
            }
            case FRIENDS -> friendsFrame.keyPressed(keyCode, input.scancode(), input.modifiers());
            case HUD -> hudTab.keyPressed(keyCode, input.modifiers());
            case CONFIG -> configTab.keyPressed(keyCode, input.modifiers());
            default -> {
            }
        }
        if (shouldCloseOnEsc && Phantom.GUI_KEY.matchesKey(input)) {
            close();
            return true;
        }
        return super.keyPressed(input);
    }

    private boolean isCapturingKeys() {
        switch (current) {
            case FRIENDS:
                return friendsFrame.isTyping();
            case HUD:
                return hudTab.isTyping();
            case CONFIG:
                return configTab.isTyping();
            case MODULES:
                for (CategoryFrame frame : frames) {
                    if (frame.getSearchButton() != null && frame.getSearchButton().isTyping()) return true;
                    for (ModuleButton moduleButton : frame.getModuleButtons()) {
                        for (ConfigButton<?> configButton : moduleButton.getConfigButtons()) {
                            if (configButton.isCapturingKeys()) return true;
                        }
                    }
                }
                return false;
            default:
                return false;
        }
    }

    @Override
    public boolean charTyped(CharInput input) {
        String value = input.asString();
        for (int i = 0; i < value.length(); i++) {
            char chr = value.charAt(i);
            switch (current) {
                case MODULES -> {
                    for (CategoryFrame frame : frames) frame.charTyped(chr, input.modifiers());
                }
                case FRIENDS -> friendsFrame.charTyped(chr, input.modifiers());
                case HUD -> hudTab.charTyped(chr);
                case CONFIG -> configTab.charTyped(chr);
                default -> {
                }
            }
        }
        return true;
    }

    /** Files dropped on the window (HUD tab: they become images). */
    @Override
    public void onFilesDropped(List<Path> paths) {
        if (current == Tab.HUD) hudTab.drop(paths);
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return shouldCloseOnEsc;
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    @Override
    public void removed() {
        MOUSE_LEFT_CLICK = false;
        MOUSE_LEFT_HOLD = false;
        MOUSE_RIGHT_CLICK = false;
        MOUSE_RIGHT_HOLD = false;
        for (CategoryFrame frame : frames) frame.setDragging(false);
        friendsFrame.setDragging(false);
        friendsFrame.stopTyping();
        ClickGuiModule gui = ClickGuiModule.getInstance();
        if (gui != null) gui.onGuiClosed();
        else Phantom.saveAll();
    }
}
