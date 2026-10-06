package org.poscompiler.core.service.impl;

import org.poscompiler.core.service.ScanFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

/**
 * Implementation of {@link ScanFolder} that lists {@code *.csv} files
 * in a directory using {@link Files#newDirectoryStream}.
 */
public class ScanFolderImpl implements ScanFolder {

    /**
     * @param directoryPath path to the directory
     * @return list of absolute paths of {@code *.csv} files
     */
    @Override
    public List<String> getCSVRoutes(String directoryPath) {
        List<String> fileList = new java.util.ArrayList<>();
        try (var stream = Files.newDirectoryStream(Paths.get(directoryPath), "*.csv")) {
            for (Path entry : stream) {
                fileList.add(entry.toAbsolutePath().toString());
            }
        } catch (IOException e) {
            throw new RuntimeException("Error scanning folder: " + e.getMessage(), e);
        }
        return fileList;
    }
}
