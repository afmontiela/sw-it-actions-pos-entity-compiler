package org.poscompiler.user.mapper;

import org.poscompiler.user.dto.LayoutUserDTO;

public class LayoutUserDTOMapper {

    public static LayoutUserDTO fromStringArray(String[] values) {
        LayoutUserDTO dto = new LayoutUserDTO();
        dto.setCompany(values[0]);
        dto.setStore(values[1]);
        dto.setOperationString(values[2]);
        dto.setModifyOS(values[3]);
        dto.setModifyApplication(values[4]);
        dto.setModifyOffline(values[5]);
        dto.setUserId(values[6]);
        dto.setUserName(values[7]);
        dto.setOsPassword(values[8]);
        dto.setApplicationPassword(values[9]);
        dto.setOfflinePassword(values[10]);
        dto.setOsPasswordExpired(values[11]);
        dto.setOsTemplateId(values[12]);
        dto.setApplicationTemplateId(values[13]);
        dto.setOfflineTemplateId(values[14]);
        return dto;
    }
}
