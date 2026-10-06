package org.poscompiler.core.service;

import java.util.List;

/**
 * Generic interface for reading CSV files.
 *
 * @param <I> the DTO type representing a CSV row
 */
public interface CsvReader<I> {
    /**
     * Reads a single CSV file and returns the parsed records.
     *
     * @param csvPath path to the CSV file
     * @return list of parsed DTOs
     */
    List<I> read(String csvPath);

    /**
     * Scans a folder for CSV files and reads all records.
     *
     * @param folderPath path to the folder
     * @return aggregated list of parsed DTOs from all CSV files
     */
    List<I> scanFolder(String folderPath);
}