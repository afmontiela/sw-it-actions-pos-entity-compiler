package org.poscompiler.core.service;

import java.util.List;

public interface TxtReader<T> {
    List<T> read(String txtPath);
}
