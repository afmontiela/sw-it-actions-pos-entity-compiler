package org.poscompiler.core.util;

import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Utility for building timestamped file paths.
 * <p>
 * Generates unique file names in the format
 * {@code <prefix>_<timestamp><extension>} inside the given directory.
 * </p>
 */
public abstract class PathUtils {

    private static final DateTimeFormatter TIMESTAMP_FORMATTER =
            DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss");

    /**
     * Builds a file path with a timestamp in the name.
     * <p>
     * Format: {@code <outputDir>/<prefix>_<yyyyMMdd_HHmmss><extension>}
     * </p>
     *
     * @param outputDir the output directory
     * @param prefix    the file name prefix (e.g. "users", "stores")
     * @param extension the file extension (e.g. ".xml")
     * @return the full timestamped file path
     */
    public static String buildTimestampedPath(String outputDir, String prefix, String extension) {
        String timestamp = LocalDateTime.now().format(TIMESTAMP_FORMATTER);
        String fileName = prefix + "_" + timestamp + extension;
        return Paths.get(outputDir, fileName).toString();
    }
}