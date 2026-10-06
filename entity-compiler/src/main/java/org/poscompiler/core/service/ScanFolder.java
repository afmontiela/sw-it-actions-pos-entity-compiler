package org.poscompiler.core.service;

import java.util.List;

/**
 * Interface for scanning directories for CSV files.
 */
public interface ScanFolder {
    /**
     * Returns the absolute paths of all CSV files in the given directory.
     *
     * @param directoryPath path to the directory
     * @return list of absolute CSV file paths
     */
    List<String> getCSVRoutes(String directoryPath);
}
