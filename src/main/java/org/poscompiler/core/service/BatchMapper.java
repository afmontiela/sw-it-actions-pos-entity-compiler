package org.poscompiler.core.service;

import java.util.List;

/**
 * Generic interface for transforming a list of DTOs into an XML batch object.
 *
 * @param <I> the input DTO type (e.g. CSV row)
 * @param <O> the output batch type (e.g. UserBatch, StoreBatch)
 */
public interface BatchMapper<I, O> {
    /**
     * Maps a list of input DTOs into a single output batch object.
     *
     * @param records list of input DTOs
     * @return the assembled batch object
     */
    O mapToBatch(List<I> records);
}