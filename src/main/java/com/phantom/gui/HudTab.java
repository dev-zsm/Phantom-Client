package com.phantom.gui;

import com.phantom.commands.CommandManager;
import com.phantom.hud.HudImage;
import com.phantom.hud.HudLayout;
import com.phantom.modules.impl.client.ClickGuiModule;
import com.phantom.modules.impl.client.HUDModule;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * "HUD" tab: drag the HUD elements where you want them, add images (drop a file on the window or type its path)
 * or draw one with the pixel editor. Wheel on an image resizes it, Del removes it, E edits it.
 */
public class HudTab {
    private final GuiScreen owner;
    private final Ui ui = new Ui("hud");
    private final Ui.TextField path = new Ui.TextField();
    private Object dragging;
    private Object hovered;
    private int lastMx, lastMy;
    private String status = "";

    public HudTab(GuiScreen owner) {
        this.owner = owner;
    }

    public void render(DrawContext ctx, int mx, int my, int sw, int sh, boolean click, boolean hold) {
        float s = Component.s();
        float top = GuiScreen.barHeight() + 6 * s;
        float pw = 200 * s;
        ui.begin(ctx, mx, my, click, hold, 6, top, pw);
        float panelH = 12 * (ui.rowHeight() + s) + 6 * s;
        GuiTheme.fillRound(ctx, 3, top - 3, pw + 6, panelH, 3, 0xCC0B0B12, true, true);
        ui.heading("HUD editor");
        ui.text("Drag an element to move it.", 0xFF999999);
        ui.text("On an image: wheel = size, Del = remove, E = edit.", 0xFF999999);
        ui.field(path, "Image file path (png / jpg)...");
        if (path.consumeSubmit() || ui.button("Import image")) importPath();
        if (ui.button("Draw a new image (32x32)")) openEditor(null);
        if (ui.button("Reset element positions")) HudLayout.resetOffsets();
        ui.text("You can also drop an image file on the window.", 0xFF999999);
        if (!status.isEmpty()) ui.text(status, 0xFF64DC8C);
        boolean overPanel = Component.isMouseOver(mx, my, 3, top - 3, pw + 6, panelH);

        // what is under the mouse (images are drawn last, so they win)
        hovered = null;
        if (!overPanel) {
            List<HudImage> images = HudLayout.images();
            for (int i = images.size() - 1; i >= 0 && hovered == null; i--) {
                HudImage image = images.get(i);
                if (Component.isMouseOver(mx, my, image.x, image.y, image.drawW(), image.drawH())) hovered = image;
            }
            if (hovered == null) {
                for (Map.Entry<String, HudLayout.Rect> e : HudLayout.bounds().entrySet()) {
                    HudLayout.Rect r = e.getValue();
                    if (r.valid && Component.isMouseOver(mx, my, r.x1, r.y1, r.x2 - r.x1, r.y2 - r.y1)) hovered = e.getKey();
                }
            }
        }
        if (!hold) dragging = null;
        if (click && hovered != null && dragging == null) dragging = hovered;
        if (hold && dragging != null) {
            float dx = mx - lastMx, dy = my - lastMy;
            if (dragging instanceof HudImage image) {
                image.x += dx;
                image.y += dy;
            } else if (dragging instanceof String id) {
                HudLayout.move(id, dx, dy, HUDModule.hudScale());
            }
        }
        lastMx = mx;
        lastMy = my;

        // outlines
        int accent = GuiTheme.accent(null, 255);
        for (Map.Entry<String, HudLayout.Rect> e : HudLayout.bounds().entrySet()) {
            HudLayout.Rect r = e.getValue();
            if (!r.valid) continue;
            boolean active = e.getKey().equals(hovered) || e.getKey().equals(dragging);
            GuiRenderer.drawBorder(ctx, (int) r.x1 - 1, (int) r.y1 - 1, (int) (r.x2 - r.x1) + 2, (int) (r.y2 - r.y1) + 2, active ? 0xFFFFFFFF : accent);
            Component.drawText(ctx, e.getKey(), r.x1, Math.max(GuiScreen.barHeight(), r.y1 - 10 * s), active ? 0xFFFFFFFF : 0xFFCCCCCC);
        }
        for (HudImage image : HudLayout.images()) {
            boolean active = image == hovered || image == dragging;
            GuiRenderer.drawBorder(ctx, (int) image.x - 1, (int) image.y - 1, (int) image.drawW() + 2, (int) image.drawH() + 2, active ? 0xFFFFFFFF : accent);
        }
    }

    private void importPath() {
        String text = path.text.trim().replace("\"", "");
        if (text.isEmpty()) {
            status = "Type or paste the path of an image.";
            return;
        }
        importFile(Path.of(text));
        path.text = "";
    }

    private void importFile(Path file) {
        try {
            HudLayout.importFile(file);
            status = "Image added: drag it where you want.";
        } catch (Exception e) {
            status = "Could not import: " + e.getMessage();
        }
    }

    public void drop(List<Path> files) {
        for (Path file : files) importFile(file);
    }

    public boolean isTyping() {
        return path.focused;
    }

    public void keyPressed(int key, int mods) {
        if (path.focused) {
            if (key == GLFW.GLFW_KEY_ESCAPE) path.focused = false;
            else path.key(key, mods);
            return;
        }
        if (hovered instanceof HudImage image) {
            if (key == GLFW.GLFW_KEY_DELETE) {
                HudLayout.remove(image);
                hovered = null;
            } else if (key == GLFW.GLFW_KEY_E) {
                openEditor(image);
            }
        }
    }

    public void charTyped(char c) {
        path.typeChar(c);
    }

    public void scrolled(double amount) {
        if (hovered instanceof HudImage image) {
            image.scale = Math.max(0.1f, Math.min(8.0f, image.scale * (amount > 0 ? 1.1f : 0.9f)));
        }
    }

    private void openEditor(HudImage image) {
        MinecraftClient mc = MinecraftClient.getInstance();
        Runnable back = () -> ClickGuiModule.getInstance().openGui(owner.getParentScreen());
        int w = 32, h = 32;
        int[] pixels = null;
        if (image != null) {
            try {
                BufferedImage in = ImageIO.read(new File(HudLayout.DIR.resolve(image.name + ".png").toString()));
                w = in.getWidth();
                h = in.getHeight();
                if (w * h > 64 * 64) {
                    status = "Too big to edit (max 64x64). Draw a new one instead.";
                    return;
                }
                pixels = in.getRGB(0, 0, w, h, null, 0, w);
            } catch (Exception e) {
                CommandManager.print(Text.literal("Could not open the image: " + e.getMessage()));
                return;
            }
        }
        mc.setScreen(new PixelEditorScreen(image == null ? "New HUD drawing" : "Edit HUD image", w, h, pixels, bi -> {
            try {
                if (image == null) HudLayout.addImage(bi);
                else HudLayout.replaceImage(image, bi);
            } catch (Exception e) {
                CommandManager.print(Text.literal("Could not save the drawing: " + e.getMessage()));
            }
        }, null, back));
    }
}
