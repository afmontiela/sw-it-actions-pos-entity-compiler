package org.poscompiler.user.dto;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Setter
@Getter
@NoArgsConstructor
public class LayoutUserDTO {
    private String company;
    private String store;
    private String operationString;
    private String modifyOS;
    private String modifyApplication;
    private String modifyOffline;
    private String userId;
    private String userName;
    private String osPassword;
    private String applicationPassword;
    private String offlinePassword;
    private String osPasswordExpired;
    private String osTemplateId;
    private String applicationTemplateId;
    private String offlineTemplateId;

    public LayoutUserDTO(String[] values) {
        company = values[0];
        store = values[1];
        operationString = values[2];
        modifyOS = values[3];
        modifyApplication = values[4];
        modifyOffline = values[5];
        userId = values[6];
        userName = values[7];
        osPassword = values[8];
        applicationPassword = values[9];
        offlinePassword = values[10];
        osPasswordExpired = values[11];
        osTemplateId = values[12];
        applicationTemplateId = values[13];
        offlineTemplateId = values[14];
    }
}