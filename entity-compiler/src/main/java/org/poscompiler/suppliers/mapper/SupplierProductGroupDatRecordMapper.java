package org.poscompiler.suppliers.mapper;

import org.poscompiler.core.mapper.Mapper;
import org.poscompiler.suppliers.binding.EnactorSupplierProductGroup;
import org.poscompiler.suppliers.dto.SupplierDatDTO;

import java.time.LocalDateTime;

public class SupplierProductGroupDatRecordMapper implements Mapper<SupplierDatDTO, EnactorSupplierProductGroup> {

    @Override
    public EnactorSupplierProductGroup mapToXML(SupplierDatDTO record) {
        EnactorSupplierProductGroup.CoreString coreString = EnactorSupplierProductGroup.CoreString.builder()
                .variant("")
                .country("MX")
                .language("es")
                .value(record.getSupplierName())
                .build();

        EnactorSupplierProductGroup.LocalisedName localisedName = EnactorSupplierProductGroup.LocalisedName.builder()
                .string(coreString)
                .build();

        return EnactorSupplierProductGroup.builder()
                .groupId(record.getSupplierId())
                .groupTypeId("productGroup")
                .groupHierarchyId("CAT_PROVEEDORES")
                .level(2)
                .level1GroupId("CAT_PROVEEDORES")
                .level2GroupId(record.getSupplierId())
                .level3GroupId("")
                .level4GroupId("")
                .level5GroupId("")
                .level6GroupId("")
                .level7GroupId("")
                .level8GroupId("")
                .level9GroupId("")
                .level10GroupId("")
                .name(record.getSupplierName())
                .localisedName(localisedName)
                .variantGroupTypeId("region")
                .variantGroupId("All")
                .variantGroupHierarchyId("All")
                .variantLevel(1)
                .lastUpdated(LocalDateTime.now())
                .build();
    }
}
