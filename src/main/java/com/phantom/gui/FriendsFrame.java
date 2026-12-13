package com.phantom.gui;

import com.google.gson.JsonObject;
import com.phantom.Phantom;
import com.phantom.friends.FriendManager;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.entity.player.PlayerEntity;
import org.lwjgl.glfw.GLFW;

import java.awt.Color;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Friend manager column of the ClickGUI: type a name + Enter (or click "+") to add a friend, click the red "x" to
 * remove one, click "+" next to a nearby player to add him. A green dot means the friend is online.
 * Drag the header to move it, right click the header to fold it, mouse wheel scrolls a long list.
 */
public class FriendsFrame extends Component {
    private static final int MAX_ROWS = 10;
    private static final int MAX_NEARBY = 6;

    private record Hit(float x, float y, float w, float h, Runnable action) {
    }

    private final List<Hit> hits = new ArrayList<>();
    private final TypingCursor cursor = new TypingCursor();
    private String buffer = "";
    private boolean typing;
    private boolean open = true;
    private boolean drag;
    private float px;
    private float py;
    private int scroll;
    private float bodyHeight;
    private float inX, inY, inW, inH;

    public FriendsFrame(float x, float y) {
        this.x = x;
        this.y = y;
        this.width = 125.0f;
        this.height = 15.0f;
    }

    // ------------------------------------------------------------------ render
    @Override
    public void render(DrawContext context, float mouseX, float mouseY, float delta) {
        float s = s();
        setHeight(textHeight() + 6.0f);
        if (drag) {
            x += GuiScreen.MOUSE_X - px;
            y += GuiScreen.MOUSE_Y - py;
        }
        px = GuiScreen.MOUSE_X;
        py = GuiScreen.MOUSE_Y;
        hits.clear();

        FriendManager manager = Phantom.FRIEND_MANAGER;
        List<String> friends = manager == null ? new ArrayList<>() : new ArrayList<>(manager.getFriends());
        List<String> nearby = nearbyPlayers(manager);
        Set<String> online = onlineNames();
        float rowH = (textHeight() + 4.0f) * s;
        float gap = s;
        scroll = Math.max(0, Math.min(scroll, Math.max(0, friends.size() - MAX_ROWS)));
        int shown = Math.min(friends.size(), MAX_ROWS);

        // body height (same layout as the drawing pass below)
        float h = 4.0f * s + rowH + 4.0f * s;
        h += friends.isEmpty() ? rowH + gap : shown * (rowH + gap);
        if (!nearby.isEmpty()) h += rowH + gap + nearby.size() * (rowH + gap);
        if (!friends.isEmpty()) h += rowH + gap;
        h += 2.0f * s;
        bodyHeight = open ? h : 0.0f;

        // header
        rect(context, gui().fixTransparency(0xEE0D0D17));
        fill(context, x, y, 2.0f * s, height * s, gui().getColor(255));
        fill(context, x, y + (height - 1.0f) * s, width * s, s, gui().getColor(80));
        drawStringScaled(context, "Friends", x + 6.0f * s, y + 4.0f * s, -1);
        String count = "(" + friends.size() + ")";
        drawStringScaled(context, count, x + (width - 4.0f) * s - textWidth(count) * s, y + 4.0f * s, 0xFFAAAAAA);
        if (!open) return;

        float bodyY = y + height * s;
        float bw = width * s;
        fill(context, x, bodyY, bw, bodyHeight, gui().fixTransparency(0xDD0F0F18));

        float cy = bodyY + 4.0f * s;

        // input row: [ name field ][+]
        float plusW = rowH;
        inX = x + 2.0f * s;
        inY = cy;
        inW = bw - 4.0f * s - plusW - gap;
        inH = rowH;
        fill(context, inX, inY, inW, inH, gui().fixTransparency(typing ? 0x55000000 : 0x33000000));
        int outline = gui().getColor(1.7f);
        fill(context, inX, inY, inW, s, outline);
        fill(context, inX, inY + inH - s, inW, s, outline);
        fill(context, inX, inY, s, inH, outline);
        fill(context, inX + inW - s, inY, s, inH, outline);
        String shownText = typing ? buffer + cursor.get(true) : (buffer.isEmpty() ? "Add friend..." : buffer);
        drawStringScaled(context, shownText, inX + 4.0f * s, inY + 3.0f * s, buffer.isEmpty() && !typing ? 0xFFAAAAAA : -1);
        float plusX = inX + inW + gap;
        boolean plusHover = isMouseOver(mouseX, mouseY, plusX, inY, plusW, inH);
        fill(context, plusX, inY, plusW, inH, plusHover ? gui().getColor(110) : gui().getColor(70));
        drawStringScaled(context, "+", plusX + (plusW - textWidth("+") * s) / 2.0f, inY + 3.0f * s, -1);
        hits.add(new Hit(plusX, inY, plusW, inH, this::submit));
        cy += rowH + 4.0f * s;

        // friends
        if (friends.isEmpty()) {
            drawStringScaled(context, "No friends yet", x + 6.0f * s, cy + 3.0f * s, 0xFF888888);
            cy += rowH + gap;
        } else {
            for (int i = scroll; i < scroll + shown; i++) {
                String name = friends.get(i);
                boolean rowHover = isMouseOver(mouseX, mouseY, x + 2.0f * s, cy, bw - 4.0f * s, rowH);
                fill(context, x + 2.0f * s, cy, bw - 4.0f * s, rowH, rowBackground(rowHover));
                boolean isOnline = online.contains(name.toLowerCase(Locale.ROOT));
                fill(context, x + 5.0f * s, cy + rowH / 2.0f - s, 2.0f * s, 2.0f * s, isOnline ? 0xFF64DC8C : 0xFF555566);
                drawStringScaled(context, name, x + 10.0f * s, cy + 3.0f * s, -1);
                float xw = rowH;
                float xx = x + bw - 2.0f * s - xw;
                boolean xHover = isMouseOver(mouseX, mouseY, xx, cy, xw, rowH);
                drawStringScaled(context, "x", xx + (xw - textWidth("x") * s) / 2.0f, cy + 3.0f * s, xHover ? 0xFFFF7777 : 0xFFF56969);
                hits.add(new Hit(xx, cy, xw, rowH, () -> {
                    if (Phantom.FRIEND_MANAGER != null) Phantom.FRIEND_MANAGER.remove(name);
                }));
                cy += rowH + gap;
            }
        }

        // nearby players
        if (!nearby.isEmpty()) {
            drawStringScaled(context, "Nearby", x + 6.0f * s, cy + 3.0f * s, 0xFF888888);
            cy += rowH + gap;
            for (String name : nearby) {
                boolean rowHover = isMouseOver(mouseX, mouseY, x + 2.0f * s, cy, bw - 4.0f * s, rowH);
                fill(context, x + 2.0f * s, cy, bw - 4.0f * s, rowH, rowBackground(rowHover));
                drawStringScaled(context, name, x + 6.0f * s, cy + 3.0f * s, 0xFFDDDDDD);
                float pw = rowH;
                float pxx = x + bw - 2.0f * s - pw;
                boolean pHover = isMouseOver(mouseX, mouseY, pxx, cy, pw, rowH);
                drawStringScaled(context, "+", pxx + (pw - textWidth("+") * s) / 2.0f, cy + 3.0f * s, pHover ? 0xFF8CF0AA : 0xFF64DC8C);
                hits.add(new Hit(pxx, cy, pw, rowH, () -> {
                    if (Phantom.FRIEND_MANAGER != null) Phantom.FRIEND_MANAGER.add(name);
                }));
                cy += rowH + gap;
            }
        }

        // clear all
        if (!friends.isEmpty()) {
            boolean hover = isMouseOver(mouseX, mouseY, x + 2.0f * s, cy, bw - 4.0f * s, rowH);
            fill(context, x + 2.0f * s, cy, bw - 4.0f * s, rowH, hover ? 0x55F56969 : 0x22F56969);
            String label = "Clear all";
            drawStringScaled(context, label, x + (bw - textWidth(label) * s) / 2.0f, cy + 3.0f * s, 0xFFF56969);
            hits.add(new Hit(x + 2.0f * s, cy, bw - 4.0f * s, rowH, () -> {
                if (Phantom.FRIEND_MANAGER != null) Phantom.FRIEND_MANAGER.clear();
            }));
        }
    }

    private int rowBackground(boolean hovered) {
        int a = hovered ? 70 : 30;
        return gui().fixTransparency(new Color(hovered ? 40 : 0, hovered ? 40 : 0, hovered ? 55 : 10, a).getRGB());
    }

    // ------------------------------------------------------------------ data
    private static List<String> nearbyPlayers(FriendManager manager) {
        List<String> out = new ArrayList<>();
        if (manager == null || mc.world == null || mc.player == null) return out;
        for (PlayerEntity player : mc.world.getPlayers()) {
            if (player == mc.player) continue;
            String name = player.getGameProfile().name();
            if (name == null || name.isEmpty() || manager.isFriend(name) || out.contains(name)) continue;
            out.add(name);
            if (out.size() >= MAX_NEARBY) break;
        }
        return out;
    }

    private static Set<String> onlineNames() {
        Set<String> names = new HashSet<>();
        if (mc.getNetworkHandler() == null) return names;
        for (PlayerListEntry entry : mc.getNetworkHandler().getPlayerList()) {
            String name = entry.getProfile().name();
            if (name != null) names.add(name.toLowerCase(Locale.ROOT));
        }
        return names;
    }

    private void submit() {
        String name = buffer.trim();
        if (!name.isEmpty() && Phantom.FRIEND_MANAGER != null) {
            Phantom.FRIEND_MANAGER.add(name);
        }
        buffer = "";
    }

    // ------------------------------------------------------------------ input
    @Override
    public void mouseClicked(double mouseX, double mouseY, int button) {
        if (isWithin(mouseX, mouseY) && button == 1) {
            open = !open;
            gui().playClick();
            return;
        }
        if (!open) return;
        if (button != 0) return;

        for (Hit hit : new ArrayList<>(hits)) {
            if (isMouseOver(mouseX, mouseY, hit.x(), hit.y(), hit.w(), hit.h())) {
                hit.action().run();
                gui().playClick();
                return;
            }
        }
        if (isMouseOver(mouseX, mouseY, inX, inY, inW, inH)) {
            typing = true;
            gui().playClick();
        } else {
            typing = false;
        }
    }

    @Override
    public void mouseReleased(double mouseX, double mouseY, int button) {
        drag = false;
    }

    @Override
    public void keyPressed(int keyCode, int scanCode, int modifiers) {
        if (!typing) return;
        switch (keyCode) {
            case GLFW.GLFW_KEY_ESCAPE -> stopTyping();
            case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> submit();
            case GLFW.GLFW_KEY_BACKSPACE -> {
                if (!buffer.isEmpty()) buffer = buffer.substring(0, buffer.length() - 1);
            }
            default -> {
            }
        }
    }

    @Override
    public void charTyped(char character, int modifiers) {
        if (!typing || buffer.length() >= 16) return;
        if (Character.isLetterOrDigit(character) || character == '_' || character == '.') buffer += character;
    }

    /** Mouse wheel over the open list scrolls the friends; returns true when it was used. */
    public boolean mouseScrolled(double mouseX, double mouseY, double amount) {
        if (!open) return false;
        List<String> friends = Phantom.FRIEND_MANAGER == null ? List.of() : Phantom.FRIEND_MANAGER.getFriends();
        if (friends.size() <= MAX_ROWS) return false;
        if (!isMouseOver(mouseX, mouseY, x, y, width * s(), height * s() + bodyHeight)) return false;
        scroll -= (int) Math.signum(amount);
        scroll = Math.max(0, Math.min(scroll, friends.size() - MAX_ROWS));
        return true;
    }

    public void stopTyping() {
        typing = false;
        buffer = "";
    }

    public boolean isTyping() {
        return typing;
    }

    public void setDragging(boolean drag) {
        this.drag = drag;
    }

    public boolean isDragging() {
        return drag;
    }

    public float getTotalHeight() {
        return height * s() + bodyHeight;
    }

    // ------------------------------------------------------------------ layout persistence
    public JsonObject toJson() {
        JsonObject obj = new JsonObject();
        obj.addProperty("x", x);
        obj.addProperty("y", y);
        obj.addProperty("open", open);
        return obj;
    }

    public void fromJson(JsonObject obj) {
        if (obj.has("x") && obj.has("y")) setPos(obj.get("x").getAsFloat(), obj.get("y").getAsFloat());
        if (obj.has("open")) open = obj.get("open").getAsBoolean();
    }
}
