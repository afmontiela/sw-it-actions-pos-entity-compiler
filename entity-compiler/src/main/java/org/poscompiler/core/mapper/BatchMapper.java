package org.poscompiler.core.mapper;

import java.util.List;

/**
 * Generic contract for wrapping a list of source records into a single
 * batch/root XML object (e.g. {@code UserBatch}, {@code ExchangeRateBatch}).
 *
 * @param <S> the source type (typically a DTO)
 * @param <B> the batch/root type that aggregates the mapped elements
 */
public interface BatchMapper<S, B> {

    /**
     * Maps a list of source records and wraps the result into a batch object.
     *
     * @param records the source records to map and wrap
     * @return a batch instance containing the mapped elements
     */
    B mapToBatch(List<S> records);
}