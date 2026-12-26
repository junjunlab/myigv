package org.broad.igv.util;

import org.broad.igv.DirectoryManager;
import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** Derived files never claim a user-provided sibling as their own. */
public final class DerivedFiles {
    private DerivedFiles() {}
    public static Path directory() {
        String override = System.getProperty("myigv.cache");
        return override == null ? DirectoryManager.getIgvDirectory().toPath().resolve("derived")
                                : Path.of(override);
    }
    public static File output(File source, String name) throws IOException {
        if (name.isBlank() || !new File(name).getName().equals(name) || name.equals(".") || name.equals(".."))
            throw new IOException("Expected a file name in the derived cache.");
        String key = source.getCanonicalPath() + "\n" + source.length() + "\n"
                + Files.getLastModifiedTime(source.toPath());
        Path dir = directory().resolve(UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)).toString());
        return Files.createDirectories(dir).resolve(name).toFile();
    }
    public static void publish(Path tmp, Path target) throws IOException {
        try {
            Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
