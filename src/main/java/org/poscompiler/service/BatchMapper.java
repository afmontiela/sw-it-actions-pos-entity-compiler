package org.poscompiler.service;

import java.util.List;

public interface BatchMapper<I, O> {
    O mapToBatch(List<I> records);
}