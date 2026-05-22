package org.poscompiler.store.service;

import org.poscompiler.store.dto.LayoutTiendaDTO;
import org.poscompiler.store.binding.StoreXML;

import java.util.List;

public interface StoreMapper {
    List<StoreXML> mapToList(List<LayoutTiendaDTO> records);
    StoreXML mapToSingle(LayoutTiendaDTO record);
}
