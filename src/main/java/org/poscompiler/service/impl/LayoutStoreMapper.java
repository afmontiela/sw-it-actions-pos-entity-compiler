package org.poscompiler.service.impl;

import org.poscompiler.dto.LayoutTiendaDTO;
import org.poscompiler.model.StoreBatch;
import org.poscompiler.model.StoreXML;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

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
        storeXML.setDescription(record.getBanner() + " " + record.getRetailerLocationDisplayName());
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
