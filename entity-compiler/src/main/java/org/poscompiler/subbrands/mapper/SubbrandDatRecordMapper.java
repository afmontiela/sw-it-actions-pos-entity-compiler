package org.poscompiler.subbrands.mapper;

import org.poscompiler.core.mapper.Mapper;
import org.poscompiler.subbrands.binding.EnactorBrand;
import org.poscompiler.subbrands.dto.SubbrandsDatDTO;

public class SubbrandDatRecordMapper implements Mapper<SubbrandsDatDTO, EnactorBrand> {

    @Override
    public EnactorBrand mapToXML(SubbrandsDatDTO record) {
        EnactorBrand.CoreString coreString = new EnactorBrand.CoreString("", "es", "MX", record.getBrandName());
        EnactorBrand.LocalisedName localisedName = new EnactorBrand.LocalisedName(coreString);
        return EnactorBrand.builder()
                .groupId(record.getBrandId())
                .groupTypeId("brand")
                .groupHierarchyId("SUBMARCAS_LIV")
                .level(2)
                .level1GroupId("SUBMARCAS_LIV")
                .level2GroupId(record.getBrandId())
                .level3GroupId("")
                .level4GroupId("")
                .level5GroupId("")
                .level6GroupId("")
                .level7GroupId("")
                .level8GroupId("")
                .level9GroupId("")
                .level10GroupId("")
                .name(record.getBrandName())
                .localisedName(localisedName)
                .variantGroupId("All")
                .variantGroupTypeId("region")
                .variantGroupHierarchyId("All")
                .variantLevel(1)
                .build();
    }
}
