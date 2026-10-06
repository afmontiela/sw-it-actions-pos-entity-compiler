package org.poscompiler.core.service.impl;

import com.opencsv.CSVReader;
import com.opencsv.exceptions.CsvValidationException;
import org.poscompiler.core.exception.InvalidCsvFileException;
import org.poscompiler.core.service.*;
import org.poscompiler.user.dto.UserCsvDTO;
import org.poscompiler.user.mapper.UserCsvRecordMapper;

import java.io.FileNotFoundException;
import java.io.FileReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

/**
 * Implementation of {@link CsvReader} using OpenCSV.
 * <p>
 * Reads CSV files skipping the header row and converts each line into
 * a {@link UserCsvDTO} via {@link UserCsvRecordMapper}. Folder scanning
 * is done in parallel using a thread pool.
 * </p>
 */
public class OpenCsvReader<T> implements CsvReader<T> {

    private static final int MAX_THREADS = Runtime.getRuntime().availableProcessors();

    private final Function<String[], T> lineMapper;

    public OpenCsvReader(Function<String[], T> lineMapper) {
        this.lineMapper = lineMapper;
    }

    /**
     * Reads a CSV file, skips the header, and maps each row to {@link UserCsvDTO}.
     *
     * @param csvPath path to the CSV file
     * @return list of parsed user DTOs
     * @throws InvalidCsvFileException
     */
    @Override
    public List<T> read(String csvPath) {

        List<T> records = new ArrayList<>();
        try (CSVReader reader = new CSVReader(new FileReader(csvPath))) {
            reader.readNext(); // skip header
            String[] line;
            while ((line = reader.readNext()) != null) {
                records.add(lineMapper.apply(line));
            }
        } catch (FileNotFoundException e) {
            throw new InvalidCsvFileException("File not found: " + csvPath, e);
        } catch (IOException | CsvValidationException e) {
            throw new InvalidCsvFileException("Error reading CSV: " + csvPath, e);
        }

        if (records.isEmpty()) {
            throw new InvalidCsvFileException("CSV file has no data rows: " + csvPath);
        }

        return records;
    }

    /**
     * Reads all CSV files from a folder in parallel using a thread pool.
     *
     * @param folderPath path to the folder
     * @return aggregated list of all parsed DTOs
     */
    @Override
    public List<T> scanFolder(String folderPath) {
        ScanFolder scanFolder = new ScanFolderImpl();
        List<String> csvPaths = scanFolder.getCSVRoutes(folderPath);
        List<T> allRecords = Collections.synchronizedList(new ArrayList<>());

        if (csvPaths.isEmpty()) {
            return allRecords;
        }

        int threadCount = Math.min(MAX_THREADS, csvPaths.size());
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);

        try {
            for (String csvPath : csvPaths) {
                executor.submit(() -> {
                    try {
                        List<T> records = read(csvPath);
                        allRecords.addAll(records);
                    } catch (Exception e) {
                        System.err.println("Error processing " + csvPath + ": " + e.getMessage());
                    }
                });
            }

            executor.shutdown();
            if (!executor.awaitTermination(60, TimeUnit.MINUTES)) {
                executor.shutdownNow();
                throw new RuntimeException("Timeout processing CSV files");
            }
        } catch (InterruptedException e) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
            throw new RuntimeException("Processing interrupted", e);
        }

        return allRecords;
    }

}
