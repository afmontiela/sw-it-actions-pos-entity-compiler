package org.poscompiler.core.service;

import java.util.List;

public interface CsvReader<I> {
    List<I> read(String csvPath);
    List<I> scanFolder(String folderPath);
}