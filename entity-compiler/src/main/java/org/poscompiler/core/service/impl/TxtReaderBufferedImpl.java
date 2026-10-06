package org.poscompiler.core.service.impl;

import org.poscompiler.core.service.TxtReader;

import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * Implementation of {@link TxtReader} that reads delimited text files
 * line by line using {@link BufferedReader}.
 * <p>
 * Configurable to skip headers, define the regex separator, expected
 * field count, and a DTO mapping function. Missing fields are filled
 * with empty strings.
 * </p>
 *
 * @param <T> the target DTO type per line
 */
public class TxtReaderBufferedImpl<T> implements TxtReader<T> {

    private final Function<String[], T> lineMapper;
    private final boolean skipHeader;
    private final int expectedFields;
    private final String separator;

    /**
     * @param lineMapper     function to map a {@code String[]} to a DTO of type {@code T}
     * @param skipHeader     whether to skip the first line (header)
     * @param expectedFields number of expected fields per line
     * @param separator      regex used to split each line
     */
    public TxtReaderBufferedImpl(Function<String[], T> lineMapper,
                                 boolean skipHeader,
                                 int expectedFields,
                                 String separator) {
        this.lineMapper = lineMapper;
        this.skipHeader = skipHeader;
        this.expectedFields = expectedFields;
        this.separator = separator;
    }

    /**
     * Reads a delimited text file line by line and maps each line to a DTO.
     *
     * @param txtPath path to the text file
     * @return list of parsed DTOs
     */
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
        } catch (IOException e) {
            throw new RuntimeException("Error reading file: " + txtPath, e);
        }

        return records;
    }
}