package org.poscompiler.store.service;

import org.poscompiler.store.dto.LayoutTiendaDTO;
import org.poscompiler.store.binding.StoreXML;

import java.util.List;

/**
 * Strategy interface for mapping raw store DTOs to JAXB store XML objects.
 * <p>Defines both batch and single-record conversion methods.</p>
 */
public interface StoreMapper {

    /**
     * Maps a list of raw store DTOs to a list of JAXB store XML objects.
     *
     * @param records the list of {@link LayoutTiendaDTO} records to map
     * @return the list of mapped {@link StoreXML} objects
     */
    List<StoreXML> mapToList(List<LayoutTiendaDTO> records);

    /**
     * Maps a single raw store DTO to a JAXB store XML object.
     *
     * @param record the {@link LayoutTiendaDTO} record to map
     * @return the mapped {@link StoreXML} object
     */
    StoreXML mapToSingle(LayoutTiendaDTO record);
}
