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

}