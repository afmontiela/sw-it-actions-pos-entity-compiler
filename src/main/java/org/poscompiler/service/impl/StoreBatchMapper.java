package org.poscompiler.service.impl;

import org.poscompiler.dto.LayoutTiendaDTO;
import org.poscompiler.model.StoreBatch;
import org.poscompiler.model.StoreXML;
import org.poscompiler.service.BatchMapper;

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
