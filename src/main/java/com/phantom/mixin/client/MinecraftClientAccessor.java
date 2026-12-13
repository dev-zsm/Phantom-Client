package com.phantom.mixin.client;

import com.mojang.authlib.minecraft.UserApiService;
import com.mojang.authlib.yggdrasil.ProfileResult;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.session.ProfileKeys;
import net.minecraft.client.session.Session;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.concurrent.CompletableFuture;

/** Account manager: swaps the logged-in account (session, profile, chat keys, user API) at runtime. */
@Mixin(MinecraftClient.class)
public interface MinecraftClientAccessor {
    @Mutable
    @Accessor("session")
    void phantom$setSession(Session session);

    @Accessor("gameProfileFuture")
    CompletableFuture<ProfileResult> phantom$getGameProfileFuture();

    @Mutable
    @Accessor("gameProfileFuture")
    void phantom$setGameProfileFuture(CompletableFuture<ProfileResult> future);

    @Accessor("profileKeys")
    ProfileKeys phantom$getProfileKeys();

    @Mutable
    @Accessor("profileKeys")
    void phantom$setProfileKeys(ProfileKeys keys);

    @Accessor("userApiService")
    UserApiService phantom$getUserApiService();

    @Mutable
    @Accessor("userApiService")
    void phantom$setUserApiService(UserApiService service);
}
