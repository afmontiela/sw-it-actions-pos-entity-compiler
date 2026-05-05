package org.poscompiler.service.impl;

import com.opencsv.CSVReader;
import com.opencsv.exceptions.CsvValidationException;
import org.poscompiler.dto.LayoutPOS;
import org.poscompiler.service.CsvReader;
import org.poscompiler.service.ScanFolder;

import java.io.FileReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public class OpenCsvReader implements CsvReader {

    private static final int MAX_THREADS = Runtime.getRuntime().availableProcessors();

    @Override
    public List<LayoutPOS> read(String csvPath) {
        List<LayoutPOS> records = new ArrayList<>();
        try (CSVReader reader = new CSVReader(new FileReader(csvPath))) {
            reader.readNext();
            String[] line;
            while ((line = reader.readNext()) != null) {
                records.add(new LayoutPOS(line));
            }
        } catch (IOException | CsvValidationException e) {
            throw new RuntimeException("Error reading CSV: " + e.getMessage(), e);
        }
        return records;
    }

    @Override
    public List<LayoutPOS> scanFolder(String folderPath) {
        ScanFolder scanFolder = new ScanFolderImpl();
        List<String> csvPaths = scanFolder.getCSVRoutes(folderPath);
        List<LayoutPOS> allRecords = Collections.synchronizedList(new ArrayList<>());

        if (csvPaths.isEmpty()) {
            return allRecords;
        }

        int threadCount = Math.min(MAX_THREADS, csvPaths.size());
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);

        try {
            for (String csvPath : csvPaths) {
                executor.submit(() -> {
                    try {
                        List<LayoutPOS> records = read(csvPath);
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
