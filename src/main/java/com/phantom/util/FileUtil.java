package com.phantom.util;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** File helpers shared by every manager that saves something in config/phantom. */
public final class FileUtil {
    private FileUtil() {
    }

    /**
     * Writes next to the file then swaps it in, so a crash or a killed game mid-write
     * never leaves a half written (or empty) file behind.
     */
    public static void writeAtomic(Path file, String content) throws IOException {
        Files.createDirectories(file.getParent());
        Path temp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(temp, content, StandardCharsets.UTF_8);
        try {
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            // Windows can refuse the atomic swap while another program reads the file: plain move instead
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
