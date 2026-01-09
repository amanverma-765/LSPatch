package org.lsposed.lspatch.loader.util;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;

/**
 * File system utilities for LSPatch runtime operations.
 *
 * <p>Provides helper methods for file operations that aren't available
 * in the standard Java NIO API, particularly recursive directory deletion.
 */
public class FileUtils {

    /**
     * Recursively deletes a directory and all its contents.
     *
     * <p>This method safely handles the case where the target doesn't exist
     * (no-op). It uses {@link Files#walkFileTree} to traverse and delete
     * all files before deleting directories (post-order traversal).
     *
     * <p>Used by LSPatch to clean up cached APK directories before
     * re-extracting updated modules or original APKs.
     *
     * @param target Path to the directory to delete
     * @throws IOException If any file deletion fails
     */
    public static void deleteFolderIfExists(Path target) throws IOException {
        if (Files.notExists(target)) return;
        Files.walkFileTree(target, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs)
                    throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException e)
                    throws IOException {
                if (e == null) {
                    Files.delete(dir);
                    return FileVisitResult.CONTINUE;
                } else {
                    throw e;
                }
            }
        });
    }
}
