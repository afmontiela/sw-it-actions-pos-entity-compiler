package org.poscompiler.service.impl;

import com.opencsv.CSVReader;
import com.opencsv.exceptions.CsvValidationException;
import org.poscompiler.dto.LayoutPOS;
import org.poscompiler.service.CsvReader;

import java.io.FileReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public class OpenCsvReader implements CsvReader {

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
}
