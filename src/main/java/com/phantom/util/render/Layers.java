package com.phantom.util.render;

import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.RenderSetup;

public class Layers {
   private static final RenderLayer GLOBAL_QUADS = RenderLayer.of(
      "global_fill", RenderSetup.builder(Pipelines.GLOBAL_QUADS_PIPELINE).build()
   );
   private static final RenderLayer GLOBAL_QUADS_DEPTH = RenderLayer.of(
      "global_fill_depth", RenderSetup.builder(Pipelines.GLOBAL_QUADS_DEPTH_PIPELINE).build()
   );
   private static final RenderLayer GLOBAL_LINES = RenderLayer.of(
      "global_lines", RenderSetup.builder(Pipelines.GLOBAL_LINES_PIPELINE).build()
   );

   public Layers() {
   }

   public static RenderLayer quads() {
      return GLOBAL_QUADS;
   }

   /** Quads that are hidden behind blocks. */
   public static RenderLayer quadsDepth() {
      return GLOBAL_QUADS_DEPTH;
   }

   public static RenderLayer lines() {
      return GLOBAL_LINES;
   }
}
