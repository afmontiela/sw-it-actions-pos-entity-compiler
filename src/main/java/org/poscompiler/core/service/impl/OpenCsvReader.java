package org.poscompiler.core.service.impl;

import com.opencsv.CSVReader;
import com.opencsv.exceptions.CsvValidationException;
import org.poscompiler.core.service.*;
import org.poscompiler.user.dto.LayoutUserDTO;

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
    public List<LayoutUserDTO> read(String csvPath) {
        List<LayoutUserDTO> records = new ArrayList<>();
        try (CSVReader reader = new CSVReader(new FileReader(csvPath))) {
            reader.readNext();
            String[] line;
            while ((line = reader.readNext()) != null) {
                records.add(new LayoutUserDTO(line));
            }
        } catch (IOException | CsvValidationException e) {
            throw new RuntimeException("Error reading CSV: " + e.getMessage(), e);
        }
        return records;
    }

    @Override
    public List<LayoutUserDTO> scanFolder(String folderPath) {
        ScanFolder scanFolder = new ScanFolderImpl();
        List<String> csvPaths = scanFolder.getCSVRoutes(folderPath);
        List<LayoutUserDTO> allRecords = Collections.synchronizedList(new ArrayList<>());

        if (csvPaths.isEmpty()) {
            return allRecords;
        }

        int threadCount = Math.min(MAX_THREADS, csvPaths.size());
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);

        try {
            for (String csvPath : csvPaths) {
                executor.submit(() -> {
                    try {
                        List<LayoutUserDTO> records = read(csvPath);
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

    public static class TXTtoXMLServiceImpl<I, O> implements TXTtoXMLService {

        private final TxtReader<I> txtReader;
        private final BatchMapper<I, O> batchMapper;
        private final XmlMarshaller xmlMarshaller;

        public TXTtoXMLServiceImpl(TxtReader<I> txtReader,
                                   BatchMapper<I, O> batchMapper,
                                   XmlMarshaller xmlMarshaller) {
            this.txtReader = txtReader;
            this.batchMapper = batchMapper;
            this.xmlMarshaller = xmlMarshaller;
        }

        @Override
        public void process(String csvPath, String xsdPath, String outputPath) {
            List<I> records = txtReader.read(csvPath);
            O batch = batchMapper.mapToBatch(records);
            xmlMarshaller.marshal(batch, xsdPath, outputPath);
        }

        @Override
        public void processFolder(String folderPath, String xsdPath, String outputPath) {

        }
    }
}
