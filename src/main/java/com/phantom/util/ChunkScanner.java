package com.phantom.util;

import com.phantom.util.traits.Util;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.minecraft.block.BlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.WorldChunk;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Feeds loaded chunks to background scanners (Search, Tunnels): every chunk that loads, every chunk that unloads,
 * and every single block change (from the world renderer hook).
 */
public final class ChunkScanner implements Util {
    public interface Listener {
        /** Runs on the scanner thread. */
        void onChunkLoad(WorldChunk chunk);

        void onChunkUnload(ChunkPos pos);

        /** Runs on the render thread when a block changes. */
        default void onBlockUpdate(BlockPos pos, BlockState state) {
        }
    }

    private static final List<Listener> LISTENERS = new CopyOnWriteArrayList<>();
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "Phantom chunk scanner");
        thread.setDaemon(true);
        return thread;
    });
    private static boolean hooked;

    private ChunkScanner() {
    }

    public static void register(Listener listener) {
        if (!hooked) {
            hooked = true;
            ClientChunkEvents.CHUNK_LOAD.register((world, chunk) -> {
                for (Listener l : LISTENERS) EXECUTOR.submit(() -> safeScan(l, chunk));
            });
            ClientChunkEvents.CHUNK_UNLOAD.register((world, chunk) -> {
                ChunkPos pos = chunk.getPos();
                for (Listener l : LISTENERS) l.onChunkUnload(pos);
            });
        }
        if (!LISTENERS.contains(listener)) LISTENERS.add(listener);
        rescan(listener);
    }

    public static void unregister(Listener listener) {
        LISTENERS.remove(listener);
    }

    /** Scans every chunk currently loaded around the player. */
    public static void rescan(Listener listener) {
        if (mc.world == null || mc.player == null) return;
        int radius = mc.options.getClampedViewDistance() + 1;
        ChunkPos center = mc.player.getChunkPos();
        for (int x = -radius; x <= radius; x++) {
            for (int z = -radius; z <= radius; z++) {
                WorldChunk chunk = mc.world.getChunkManager().getChunk(center.x + x, center.z + z, ChunkStatus.FULL, false);
                if (chunk != null) EXECUTOR.submit(() -> safeScan(listener, chunk));
            }
        }
    }

    /** Called by MixinWorldRenderer.updateBlock. */
    public static void onBlockUpdate(BlockPos pos, BlockState state) {
        for (Listener l : LISTENERS) l.onBlockUpdate(pos, state);
    }

    private static void safeScan(Listener listener, WorldChunk chunk) {
        if (!LISTENERS.contains(listener)) return;
        try {
            listener.onChunkLoad(chunk);
        } catch (Exception ignored) {
            // the chunk changed while we read it: the block updates catch up
        }
    }
}
