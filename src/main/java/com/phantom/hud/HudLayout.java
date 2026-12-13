package com.phantom.hud;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.phantom.Phantom;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.DrawContext;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Where the HUD elements sit: a movable offset for every built-in element (watermark, array list...) and the
 * custom images. The HUD tab of the GUI edits this; it is saved with the config.
 */
public final class HudLayout {
    public static final Path DIR = FabricLoader.getInstance().getConfigDir().resolve("phantom").resolve("hud");
    private static final int MAX_IMAGE_SIZE = 256;

    public static final class Rect {
        public float x1, y1, x2, y2;
        public boolean valid;
    }

    private static final Map<String, float[]> OFFSETS = new LinkedHashMap<>();
    private static final Map<String, Rect> BOUNDS = new LinkedHashMap<>();
    private static final List<HudImage> IMAGES = new CopyOnWriteArrayList<>();

    private static String current;
    private static float scale = 1.0f;
    private static float bx1, by1, bx2, by2;

    private HudLayout() {
    }

    // ------------------------------------------------------------------ built-in elements
    /** Starts an element: it is drawn moved by its saved offset, and its bounds are recorded. */
    public static void begin(DrawContext context, String id, float hudScale) {
        float[] o = OFFSETS.computeIfAbsent(id, k -> new float[2]);
        context.getMatrices().pushMatrix();
        context.getMatrices().translate(o[0], o[1]);
        current = id;
        scale = hudScale;
        bx1 = by1 = Float.MAX_VALUE;
        bx2 = by2 = -Float.MAX_VALUE;
    }

    /** Called by the HUD panel helper while an element is being drawn. */
    public static void expand(int x1, int y1, int x2, int y2) {
        if (current == null) return;
        bx1 = Math.min(bx1, x1);
        by1 = Math.min(by1, y1);
        bx2 = Math.max(bx2, x2);
        by2 = Math.max(by2, y2);
    }

    public static void end(DrawContext context) {
        context.getMatrices().popMatrix();
        if (current == null) return;
        Rect r = BOUNDS.computeIfAbsent(current, k -> new Rect());
        float[] o = OFFSETS.get(current);
        if (bx2 > bx1 && by2 > by1) {
            r.x1 = (bx1 + o[0]) * scale;
            r.y1 = (by1 + o[1]) * scale;
            r.x2 = (bx2 + o[0]) * scale;
            r.y2 = (by2 + o[1]) * scale;
            r.valid = true;
        } else {
            r.valid = false;
        }
        current = null;
    }

    public static Map<String, Rect> bounds() {
        return BOUNDS;
    }

    /** Moves a built-in element by a mouse delta (screen units). */
    public static void move(String id, float dx, float dy, float hudScale) {
        float[] o = OFFSETS.computeIfAbsent(id, k -> new float[2]);
        o[0] += dx / hudScale;
        o[1] += dy / hudScale;
    }

    public static void resetOffsets() {
        OFFSETS.clear();
    }

    // ------------------------------------------------------------------ images
    public static List<HudImage> images() {
        return IMAGES;
    }

    public static void renderImages(DrawContext context) {
        for (HudImage image : IMAGES) image.draw(context);
    }

    public static HudImage importFile(Path source) throws IOException {
        BufferedImage in = ImageIO.read(source.toFile());
        if (in == null) throw new IOException("unsupported image (use png / jpg / gif)");
        return addImage(shrink(in));
    }

    public static HudImage addImage(BufferedImage image) throws IOException {
        String name = "img_" + System.currentTimeMillis();
        Files.createDirectories(DIR);
        ImageIO.write(image, "png", DIR.resolve(name + ".png").toFile());
        HudImage hud = new HudImage(name);
        IMAGES.add(hud);
        Phantom.saveAll();
        return hud;
    }

    public static void replaceImage(HudImage hud, BufferedImage image) {
        try {
            ImageIO.write(image, "png", DIR.resolve(hud.name + ".png").toFile());
            hud.release();
        } catch (IOException e) {
            Phantom.LOGGER.error("Could not save the HUD image {}", hud.name, e);
        }
    }

    public static void remove(HudImage hud) {
        IMAGES.remove(hud);
        hud.release();
        try {
            Files.deleteIfExists(DIR.resolve(hud.name + ".png"));
        } catch (IOException ignored) {
            // the file just stays unused
        }
    }

    /** ARGB copy, downscaled so the biggest side is at most 256 px. */
    private static BufferedImage shrink(BufferedImage in) {
        int w = in.getWidth(), h = in.getHeight();
        double k = Math.min(1.0, MAX_IMAGE_SIZE / (double) Math.max(w, h));
        int nw = Math.max(1, (int) Math.round(w * k)), nh = Math.max(1, (int) Math.round(h * k));
        BufferedImage out = new BufferedImage(nw, nh, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(in, 0, 0, nw, nh, null);
        g.dispose();
        return out;
    }

    // ------------------------------------------------------------------ persistence (part of config.json)
    public static JsonObject toJson() {
        JsonObject root = new JsonObject();
        JsonObject offsets = new JsonObject();
        for (Map.Entry<String, float[]> e : OFFSETS.entrySet()) {
            JsonArray a = new JsonArray();
            a.add(Math.round(e.getValue()[0] * 10.0f) / 10.0f);
            a.add(Math.round(e.getValue()[1] * 10.0f) / 10.0f);
            offsets.add(e.getKey(), a);
        }
        root.add("offsets", offsets);
        JsonArray images = new JsonArray();
        for (HudImage image : IMAGES) {
            JsonObject o = new JsonObject();
            o.addProperty("name", image.name);
            o.addProperty("x", Math.round(image.x * 10.0f) / 10.0f);
            o.addProperty("y", Math.round(image.y * 10.0f) / 10.0f);
            o.addProperty("scale", Math.round(image.scale * 100.0f) / 100.0f);
            images.add(o);
        }
        root.add("images", images);
        return root;
    }

    public static void fromJson(JsonObject root) {
        OFFSETS.clear();
        if (root.get("offsets") instanceof JsonObject offsets) {
            for (Map.Entry<String, com.google.gson.JsonElement> e : offsets.entrySet()) {
                if (e.getValue() instanceof JsonArray a && a.size() == 2) {
                    OFFSETS.put(e.getKey(), new float[] {a.get(0).getAsFloat(), a.get(1).getAsFloat()});
                }
            }
        }
        for (HudImage image : IMAGES) image.release();
        IMAGES.clear();
        if (root.get("images") instanceof JsonArray images) {
            for (com.google.gson.JsonElement element : images) {
                if (!(element instanceof JsonObject o) || !o.has("name")) continue;
                String name = o.get("name").getAsString();
                if (!Files.exists(DIR.resolve(name + ".png"))) continue;
                HudImage image = new HudImage(name);
                if (o.has("x")) image.x = o.get("x").getAsFloat();
                if (o.has("y")) image.y = o.get("y").getAsFloat();
                if (o.has("scale")) image.scale = o.get("scale").getAsFloat();
                IMAGES.add(image);
            }
        }
    }
}
