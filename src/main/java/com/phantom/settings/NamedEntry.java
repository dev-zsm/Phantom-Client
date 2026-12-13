/*
 * ─────────────────────────────────────────────
 * Licensed under the MIT License.
 *
 * Zio is not affiliated with or endorsed by Mio.
 * Provided "as is", without warranty of any kind.
 * ─────────────────────────────────────────────
 */

package com.phantom.settings;

import net.minecraft.text.Text;

public interface NamedEntry {
   String getName();

   default NamedEntry withName(String name) {
      return () -> name;
   }

   default Text getDisplayComponent() {
      return Text.literal(this.getName());
   }
}
