package org.poscompiler.service;

import org.poscompiler.dto.LayoutPOS;

import java.util.List;

public interface CsvReader {
    List<LayoutPOS> read(String csvPath);
    List<LayoutPOS> scanFolder(String folderPath);
}
