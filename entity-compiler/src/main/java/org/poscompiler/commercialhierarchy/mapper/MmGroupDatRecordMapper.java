package org.poscompiler.commercialhierarchy.mapper;

import org.poscompiler.commercialhierarchy.binding.EnactorMmGroupXML;
import org.poscompiler.commercialhierarchy.dto.CommercialHierarchyDatDTO;
import org.poscompiler.core.mapper.Mapper;

import java.time.LocalDateTime;

public class MmGroupDatRecordMapper implements Mapper<CommercialHierarchyDatDTO, EnactorMmGroupXML> {
    @Override
    public EnactorMmGroupXML mapToXML(CommercialHierarchyDatDTO record) {
        EnactorMmGroupXML enactorMmGroupXML = new EnactorMmGroupXML();
        enactorMmGroupXML.setGroupId(record.getGrupoArt());
        enactorMmGroupXML.setLevel(
                "HOMBRE".equals(record.getDescDireccion()) ? "4" : "3"
        );
        enactorMmGroupXML.setLevel2GroupId(record.getDireccion().replaceFirst("^0+", ""));
        enactorMmGroupXML.setLevel3GroupId(record.getSeccion());
        enactorMmGroupXML.setLevel4GroupId(record.getGrupoArt());
        enactorMmGroupXML.setName(record.getGrupoArt() +  " - " + record.getDenomGrArtic());

        EnactorMmGroupXML.CoreString coreString = new EnactorMmGroupXML.CoreString();
        coreString.setCountry("MX");
        coreString.setLanguage("es");
        coreString.setVariant("");
        coreString.setValue(record.getGrupoArt() +  " - " + record.getDenomGrArtic());
        EnactorMmGroupXML.LocalisedName localisedName = new EnactorMmGroupXML.LocalisedName();
        localisedName.setCoreString(coreString);
        enactorMmGroupXML.setLocalisedName(localisedName);

        enactorMmGroupXML.setVariantGroupId("MEX");
        enactorMmGroupXML.setVariantGroupTypeId("region");
        enactorMmGroupXML.setVariantGroupHierarchyId("All");
        enactorMmGroupXML.setVariantLevel(record.getDireccion().replaceFirst("^0+", ""));
        enactorMmGroupXML.setLastUpdated(LocalDateTime.now());
        enactorMmGroupXML.setAllowPriceEntry(false);
        enactorMmGroupXML.setConcession(false);
        enactorMmGroupXML.setForceMessageAcknowledgement(false);
        enactorMmGroupXML.setQuantityEntry(false);

        EnactorMmGroupXML.FasciaId fasciaId = new EnactorMmGroupXML.FasciaId();
        fasciaId.setGroupTypeId("fascia");
        enactorMmGroupXML.setFasciaId(fasciaId);

        enactorMmGroupXML.setGroupTypeId("mmGroup");
        enactorMmGroupXML.setGroupHierarchyId("MMG-EPL");
        enactorMmGroupXML.setLevel1GroupId("MMG-EPL");

        return enactorMmGroupXML;
    }
}
