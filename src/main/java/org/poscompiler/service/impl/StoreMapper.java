package org.poscompiler.service.impl;

import org.poscompiler.dto.LayoutTiendaDTO;
import org.poscompiler.model.StoreXML;

import java.util.List;

public interface StoreMapper {
    List<StoreXML> mapToList(List<LayoutTiendaDTO> records);
    StoreXML mapToSingle(LayoutTiendaDTO record);
}
