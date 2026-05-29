package org.poscompiler.store.service.impl;

import org.poscompiler.store.dto.LayoutTiendaDTO;
import org.poscompiler.store.binding.StoreXML;
import org.poscompiler.store.service.StoreMapper;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Implementation of {@link StoreMapper} that converts {@link LayoutTiendaDTO} records
 * into {@link StoreXML} JAXB objects using hardcoded placeholder values for fields
 * not present in the input layout (template key, branch number, safe details).
 */
public class LayoutStoreMapper implements StoreMapper {
    @Override
    public List<StoreXML> mapToList(List<LayoutTiendaDTO> records) {
        List<StoreXML> batches = new ArrayList<>(records.size());
        for (LayoutTiendaDTO record : records) {
            batches.add(mapToSingle(record));
        }
        return batches;
    }

    @Override
    public StoreXML mapToSingle(LayoutTiendaDTO record) {
        StoreXML storeXML = new StoreXML();
        storeXML.setDescription("description");
        storeXML.setLocationType("store");
        storeXML.setStartDate(LocalDateTime.now());

        storeXML.getLocationAddress().setOrganisation(
                record.getRetailerLocationDisplayName()
        );

        storeXML.getLocationAddress().setStreet1(
                record.getAddress()
        );

        storeXML.setLocationId(record.getStoreNumber());
        storeXML.setIsLive(true);
        storeXML.setCustomerForwarderSurcharge(0);

        storeXML.setTemplateKey("BOUTIQUE-BR");
        storeXML.setBranchNumber(8888);

        storeXML.getSafe()
                .setInsuranceLimit(0);
        storeXML.getSafe()
                .setSafeId("CAJA_SERV");
        storeXML.getSafe()
                .setName("Caja de servicio");

        return storeXML;
    }
}
