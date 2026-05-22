package org.poscompiler.core.service.impl;

import org.poscompiler.core.service.TxtReader;

import java.io.BufferedReader;
import java.io.FileReader;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

public class TxtReaderBufferedImpl<T> implements TxtReader<T> {

    // Función para transformar un arreglo de Strings en el dto generico
    private final Function<String[], T> lineMapper;
    private final boolean skipHeader;
    private final int expectedFields;
    private final String separator;

    public TxtReaderBufferedImpl(Function<String[], T> lineMapper,
                                 boolean skipHeader,
                                 int expectedFields,
                                 String separator) {
        this.lineMapper = lineMapper;
        this.skipHeader = skipHeader;
        this.expectedFields = expectedFields;
        this.separator = separator;
    }

    @Override
    public List<T> read(String txtPath) {
        List<T> records = new ArrayList<>();

        try (BufferedReader br = new BufferedReader(new FileReader(txtPath))) {
            if (skipHeader) { // si es necesario ignorar los headers
                br.readLine();
            }

            String line;
            while ((line = br.readLine()) != null) {
                // ignorar lineas vacias
                if (line.trim().isEmpty()) {
                    continue;
                }

                List<String> fields = new ArrayList<>(List.of(
                        line.split(separator, -1) // -1 para incluir los campos vacios
                ));

                // Si no están los campos completos, rellenar dinámicamente
                while (fields.size() < expectedFields) {
                    fields.add("");
                }

                // convertimos la lista de Strings al DTO <T>
                // usando la función que inyectamos en el constructor
                T record = lineMapper.apply(fields.toArray(new String[0]));
                records.add(record);
            }
        } catch (Exception e) {
            e.printStackTrace();
        }

        return records;
    }
}