package org.poscompiler.store.service.impl;

import org.poscompiler.store.dto.LayoutTiendaDTO;
import org.poscompiler.store.binding.StoreBatch;
import org.poscompiler.store.binding.StoreXML;
import org.poscompiler.core.service.BatchMapper;
import org.poscompiler.store.service.StoreMapper;

import java.util.List;

public class StoreBatchMapper implements BatchMapper<LayoutTiendaDTO, StoreBatch> {

    private final StoreMapper storeMapper;

    public StoreBatchMapper(StoreMapper storeMapper) {
        this.storeMapper = storeMapper;
    }

    @Override
    public StoreBatch mapToBatch(List<LayoutTiendaDTO> records) {
        List<StoreXML> storeXMLS = storeMapper.mapToList(records);
        StoreBatch storeBatch = new StoreBatch();
        storeBatch.setBatches(storeXMLS);
        return storeBatch;
    }
}
