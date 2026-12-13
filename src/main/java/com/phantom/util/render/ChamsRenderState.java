package com.phantom.util.render;

/** Chams flag stored on a living entity render state (set in updateRenderState, read in getRenderLayer). */
public interface ChamsRenderState {
    boolean phantom$isChamsXray();

    void phantom$setChamsXray(boolean xray);
}
