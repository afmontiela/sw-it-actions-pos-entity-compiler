package org.poscompiler.service;

import java.util.List;

public interface TxtReader<T> {
    List<T> read(String txtPath);
}
