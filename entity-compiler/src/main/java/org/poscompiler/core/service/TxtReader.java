package org.poscompiler.core.service;

import java.util.List;

/**
 * Generic interface for reading delimited text files.
 *
 * @param <T> the DTO type representing a file line
 */
public interface TxtReader<T> {
    /**
     * Reads a delimited text file and returns the parsed records.
     *
     * @param txtPath path to the text file
     * @return list of parsed DTOs
     */
    List<T> read(String txtPath);
}
