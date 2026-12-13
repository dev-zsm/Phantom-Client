package com.phantom.gui;

import com.phantom.Phantom;
import com.phantom.account.AccountManager;
import com.phantom.account.AccountManager.Account;
import com.phantom.modules.impl.client.ClickGuiModule;
import com.phantom.modules.impl.client.IrcModule;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.PlayerSkinDrawer;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.client.util.DefaultSkinHelper;
import net.minecraft.text.Text;
import net.minecraft.util.Uuids;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;

/**
 * Account manager screen (Meteor style). Left: saved accounts (Original + cracked) with Login / Delete and an
 * "add cracked account" field. Right: your friends and whether they are online - on the Phantom IRC (any
 * server, they use Phantom right now) or on the server you are playing on.
 */
public class AccountsScreen extends Screen {
    private static final int ROW = 22;
    private static final int PANEL_BG = 0xC0101018;
    private static final int ROW_HOVER = 0x30FFFFFF;
    private static final int GRAY = 0xFFAAAAAA;
    private static final int GREEN = 0xFF55FF55;
    private static final int YELLOW = 0xFFFFD84A;

    private final Screen parent;
    private final AccountManager manager = Phantom.ACCOUNT_MANAGER;
    private Account selected;
    private TextFieldWidget nameField;
    private ButtonWidget loginButton;
    private ButtonWidget deleteButton;
    private String message = "";
    private int messageColor = GRAY;
    private int accountScroll;
    private int friendScroll;

    public AccountsScreen(Screen parent) {
        super(Text.literal("Comptes"));
        this.parent = parent;
    }

    // ------------------------------------------------------------------ layout
    private int leftX() { return 16; }
    private int panelW() { return width / 2 - 24; }
    private int rightX() { return width / 2 + 8; }
    private int listY() { return 40; }
    private int listH() { return height - 40 - 78; }

    @Override
    protected void init() {
        int bottom = height - 30;
        int lx = leftX();
        int w = panelW();
        loginButton = addDrawableChild(ButtonWidget.builder(Text.literal("Se connecter"), b -> loginSelected())
                .dimensions(lx, bottom - 26, w / 2 - 2, 20).build());
        deleteButton = addDrawableChild(ButtonWidget.builder(Text.literal("Supprimer"), b -> deleteSelected())
                .dimensions(lx + w / 2 + 2, bottom - 26, w / 2 - 2, 20).build());
        nameField = addDrawableChild(new TextFieldWidget(textRenderer, lx, bottom, w - 84, 20, Text.literal("Pseudo")));
        nameField.setMaxLength(16);
        nameField.setPlaceholder(Text.literal("Pseudo (crack)"));
        addDrawableChild(ButtonWidget.builder(Text.literal("Ajouter"), b -> addCracked())
                .dimensions(lx + w - 80, bottom, 80, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Retour"), b -> close())
                .dimensions(rightX() + panelW() - 100, bottom, 100, 20).build());
        updateButtons();
    }

    private void updateButtons() {
        boolean has = selected != null;
        loginButton.active = has && !manager.isCurrent(selected);
        deleteButton.active = has && selected.type() != AccountManager.Type.ORIGINAL;
    }

    // ------------------------------------------------------------------ actions
    private void loginSelected() {
        if (selected == null) return;
        manager.login(selected);
        setMessage("Connecté en tant que " + manager.currentName() + " (valable pour le prochain serveur)", GREEN);
        updateButtons();
    }

    private void deleteSelected() {
        if (selected == null || selected.type() == AccountManager.Type.ORIGINAL) return;
        manager.remove(selected);
        setMessage("Compte " + selected.name() + " supprimé", GRAY);
        selected = null;
        updateButtons();
    }

    private void addCracked() {
        String name = nameField.getText().trim();
        if (!AccountManager.isValidName(name)) {
            setMessage("Pseudo invalide : 3 à 16 caractères, lettres, chiffres ou _", 0xFFFF5555);
            return;
        }
        if (manager.addCracked(name)) {
            nameField.setText("");
            setMessage("Compte crack " + name + " ajouté", GREEN);
        } else {
            setMessage(name + " est déjà dans la liste", YELLOW);
        }
    }

    private void setMessage(String text, int color) {
        message = text;
        messageColor = color;
    }

    @Override
    public void close() {
        if (client != null) client.setScreen(parent);
    }

    // ------------------------------------------------------------------ render
    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        int accent = accent();
        context.drawCenteredTextWithShadow(textRenderer, "Comptes", width / 2, 10, -1);
        context.drawCenteredTextWithShadow(textRenderer, "Connecté : " + manager.currentName(), width / 2, 22, GRAY);

        // accounts panel
        int lx = leftX();
        int w = panelW();
        int y0 = listY();
        int h = listH();
        context.fill(lx, y0 - 2, lx + w, y0 + h, PANEL_BG);
        context.fill(lx, y0 - 2, lx + 2, y0 + h, accent);
        List<Account> accounts = manager.getAccounts();
        int visible = h / ROW;
        accountScroll = Math.max(0, Math.min(accountScroll, Math.max(0, accounts.size() - visible)));
        context.enableScissor(lx, y0, lx + w, y0 + h);
        for (int i = accountScroll; i < accounts.size() && i < accountScroll + visible + 1; i++) {
            Account account = accounts.get(i);
            int ry = y0 + (i - accountScroll) * ROW;
            boolean hover = mouseX >= lx && mouseX < lx + w && mouseY >= ry && mouseY < ry + ROW && mouseY < y0 + h;
            if (account.equals(selected)) context.fill(lx + 2, ry, lx + w, ry + ROW, (accent & 0x00FFFFFF) | 0x60000000);
            else if (hover) context.fill(lx + 2, ry, lx + w, ry + ROW, ROW_HOVER);
            String name = account.type() == AccountManager.Type.ORIGINAL ? manager.originalName() : account.name();
            PlayerSkinDrawer.draw(context, DefaultSkinHelper.getSkinTextures(Uuids.getOfflinePlayerUuid(name)), lx + 6, ry + 3, 16);
            context.drawTextWithShadow(textRenderer, name, lx + 28, ry + 3, -1);
            String type = account.type() == AccountManager.Type.ORIGINAL ? "Launcher" : "Crack";
            context.drawTextWithShadow(textRenderer, type, lx + 28, ry + 12, GRAY);
            if (manager.isCurrent(account)) {
                String tag = "actif";
                context.drawTextWithShadow(textRenderer, tag, lx + w - 8 - textRenderer.getWidth(tag), ry + 7, GREEN);
            }
        }
        context.disableScissor();

        // friends panel
        int rx = rightX();
        context.fill(rx, y0 - 2, rx + w, y0 + h, PANEL_BG);
        context.fill(rx, y0 - 2, rx + 2, y0 + h, accent);
        IrcModule irc = IrcModule.getInstance();
        context.drawTextWithShadow(textRenderer, "Amis", rx + 6, y0 + 2, -1);
        String ircStatus = "IRC : " + (irc == null ? "indisponible" : irc.getStatus());
        context.drawTextWithShadow(textRenderer, textRenderer.trimToWidth(ircStatus, w - 12), rx + 6, y0 + 12, GRAY);
        List<Friend> friends = friends();
        int fy0 = y0 + 26;
        int fVisible = (h - 26) / 14;
        friendScroll = Math.max(0, Math.min(friendScroll, Math.max(0, friends.size() - fVisible)));
        if (friends.isEmpty()) {
            context.drawTextWithShadow(textRenderer, "Aucun ami (.friends add <pseudo>)", rx + 6, fy0, GRAY);
        }
        context.enableScissor(rx, fy0, rx + w, y0 + h);
        for (int i = friendScroll; i < friends.size() && i < friendScroll + fVisible + 1; i++) {
            Friend friend = friends.get(i);
            int fy = fy0 + (i - friendScroll) * 14;
            context.fill(rx + 7, fy + 2, rx + 12, fy + 7, friend.color());
            context.drawTextWithShadow(textRenderer, friend.name(), rx + 16, fy, -1);
            String status = friend.status();
            context.drawTextWithShadow(textRenderer, status, rx + w - 8 - textRenderer.getWidth(status), fy, friend.color());
        }
        context.disableScissor();

        if (!message.isEmpty()) context.drawCenteredTextWithShadow(textRenderer, message, width / 2, height - 52 - 26, messageColor);
        super.render(context, mouseX, mouseY, delta);
    }

    private static int accent() {
        ClickGuiModule gui = ClickGuiModule.getInstance();
        Color c = gui != null ? gui.getBaseColor() : new Color(130, 60, 220);
        return c.getRGB() | 0xFF000000;
    }

    /** Friends sorted: on Phantom IRC, then on your server, then offline. */
    private List<Friend> friends() {
        List<Friend> online = new ArrayList<>();
        List<Friend> here = new ArrayList<>();
        List<Friend> offline = new ArrayList<>();
        for (String name : Phantom.FRIEND_MANAGER.getFriends()) {
            boolean onIrc = IrcModule.isPhantomUser(name);
            boolean onServer = onServer(name);
            if (onIrc) online.add(new Friend(name, onServer ? "En ligne (Phantom, ici)" : "En ligne (Phantom)", GREEN));
            else if (onServer) here.add(new Friend(name, "Sur ton serveur", YELLOW));
            else offline.add(new Friend(name, "Hors ligne", GRAY));
        }
        online.addAll(here);
        online.addAll(offline);
        return online;
    }

    private boolean onServer(String name) {
        if (client == null || client.getNetworkHandler() == null) return false;
        for (PlayerListEntry entry : client.getNetworkHandler().getPlayerList()) {
            if (entry.getProfile().name().equalsIgnoreCase(name)) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ input
    @Override
    public boolean mouseClicked(Click click, boolean doubled) {
        double mx = click.x();
        double my = click.y();
        int lx = leftX();
        int w = panelW();
        int y0 = listY();
        if (click.button() == 0 && mx >= lx && mx < lx + w && my >= y0 && my < y0 + listH()) {
            int index = accountScroll + (int) ((my - y0) / ROW);
            List<Account> accounts = manager.getAccounts();
            if (index >= 0 && index < accounts.size()) {
                selected = accounts.get(index);
                updateButtons();
                if (doubled && !manager.isCurrent(selected)) loginSelected();
                return true;
            }
        }
        return super.mouseClicked(click, doubled);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        if (mouseX < width / 2.0) accountScroll -= (int) Math.signum(verticalAmount);
        else friendScroll -= (int) Math.signum(verticalAmount);
        return true;
    }

    private record Friend(String name, String status, int color) {}
}
