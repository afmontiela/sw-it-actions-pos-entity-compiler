package org.poscompiler.store.mapper;

import org.poscompiler.core.mapper.Mapper;
import org.poscompiler.store.dto.StoreDatDTO;
import org.poscompiler.store.binding.EnactorStoreXML;

import java.time.LocalDateTime;

/**
 * Implementation of {@link StoreMapper} that converts {@link StoreDatDTO} records
 * into {@link EnactorStoreXML} JAXB objects using hardcoded placeholder values for fields
 * not present in the input layout (template key, branch number, safe details).
 */
public class StoreDatRecordMapper implements Mapper<StoreDatDTO, EnactorStoreXML> {
    @Override
    public EnactorStoreXML mapToXML(StoreDatDTO record) {
        EnactorStoreXML storeXML = new EnactorStoreXML();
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
