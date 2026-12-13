package com.phantom.account;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.minecraft.UserApiService;
import com.mojang.authlib.yggdrasil.ProfileResult;
import com.phantom.Phantom;
import com.phantom.mixin.client.MinecraftClientAccessor;
import com.phantom.util.FileUtil;
import com.phantom.util.traits.Util;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.session.ProfileKeys;
import net.minecraft.client.session.Session;
import net.minecraft.util.Uuids;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;

/**
 * Account manager (Meteor style): a saved list of accounts you can switch to without restarting the game.
 * The launcher account is always kept as "Original" and can be logged back into.
 * Saved in config/phantom/accounts.json (cracked accounts are just names: nothing secret is stored).
 */
public final class AccountManager implements Util {
    public enum Type { ORIGINAL, CRACKED }

    public record Account(String name, Type type) {}

    private static final Pattern VALID_NAME = Pattern.compile("^[A-Za-z0-9_]{3,16}$");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final Path file = FabricLoader.getInstance().getConfigDir().resolve("phantom").resolve("accounts.json");
    private final List<Account> accounts = new ArrayList<>();
    /** The launcher login, captured the first time we switch away from it. */
    private Snapshot original;

    public AccountManager() {
        load();
    }

    public List<Account> getAccounts() {
        return accounts;
    }

    public static boolean isValidName(String name) {
        return name != null && VALID_NAME.matcher(name).matches();
    }

    /** @return false if the name is invalid or already in the list */
    public boolean addCracked(String name) {
        if (!isValidName(name)) return false;
        for (Account account : accounts) {
            if (account.type() == Type.CRACKED && account.name().equalsIgnoreCase(name)) return false;
        }
        accounts.add(new Account(name, Type.CRACKED));
        save();
        return true;
    }

    public void remove(Account account) {
        if (account.type() == Type.ORIGINAL) return;
        accounts.remove(account);
        save();
    }

    public String currentName() {
        return mc.getSession().getUsername();
    }

    public boolean isCurrent(Account account) {
        if (account.type() == Type.ORIGINAL) return original == null || original.session == mc.getSession();
        return original != null && original.session != mc.getSession() && currentName().equals(account.name());
    }

    /** The launcher account's name (the current one until we switch away). */
    public String originalName() {
        return original != null ? original.session.getUsername() : currentName();
    }

    /** Switches the game to this account (takes effect for the next server you join). */
    public void login(Account account) {
        MinecraftClientAccessor client = (MinecraftClientAccessor) mc;
        if (original == null) {
            original = new Snapshot(mc.getSession(), client.phantom$getGameProfileFuture(),
                    client.phantom$getProfileKeys(), client.phantom$getUserApiService());
        }
        if (account.type() == Type.ORIGINAL) {
            client.phantom$setSession(original.session);
            client.phantom$setGameProfileFuture(original.profile);
            client.phantom$setProfileKeys(original.keys);
            client.phantom$setUserApiService(original.userApi);
        } else {
            UUID uuid = Uuids.getOfflinePlayerUuid(account.name());
            client.phantom$setSession(new Session(account.name(), uuid, "", Optional.empty(), Optional.empty()));
            client.phantom$setGameProfileFuture(CompletableFuture.completedFuture(new ProfileResult(new GameProfile(uuid, account.name()))));
            // no chat signing keys and no Mojang user API for an offline account
            client.phantom$setProfileKeys(ProfileKeys.MISSING);
            client.phantom$setUserApiService(UserApiService.OFFLINE);
        }
        Phantom.LOGGER.info("Logged in as {} ({})", currentName(), account.type());
    }

    // ------------------------------------------------------------------ storage
    private void load() {
        accounts.clear();
        accounts.add(new Account("Original", Type.ORIGINAL));
        if (!Files.exists(file)) return;
        try {
            JsonElement root = JsonParser.parseString(Files.readString(file));
            if (!(root instanceof JsonArray array)) return;
            for (JsonElement element : array) {
                if (!(element instanceof JsonObject obj) || !obj.has("name")) continue;
                String name = obj.get("name").getAsString();
                if (isValidName(name)) accounts.add(new Account(name, Type.CRACKED));
            }
        } catch (Exception e) {
            Phantom.LOGGER.warn("Could not read {}", file, e);
        }
    }

    private void save() {
        JsonArray array = new JsonArray();
        for (Account account : accounts) {
            if (account.type() == Type.ORIGINAL) continue;
            JsonObject obj = new JsonObject();
            obj.addProperty("name", account.name());
            obj.addProperty("type", "cracked");
            array.add(obj);
        }
        try {
            FileUtil.writeAtomic(file, GSON.toJson(array));
        } catch (IOException e) {
            Phantom.LOGGER.error("Could not save {}", file, e);
        }
    }

    private record Snapshot(Session session, CompletableFuture<ProfileResult> profile, ProfileKeys keys, UserApiService userApi) {}
}
