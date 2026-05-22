package org.poscompiler.core.service.impl;

import org.poscompiler.core.service.ScanFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

public class ScanFolderImpl implements ScanFolder {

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
