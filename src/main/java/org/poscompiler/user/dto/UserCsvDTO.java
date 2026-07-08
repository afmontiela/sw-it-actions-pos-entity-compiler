package org.poscompiler.user.dto;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * DTO representing a raw user record parsed from a CSV layout file.
 * <p>Contains all fields extracted from the input CSV, including credentials,
 * template identifiers, and operation flags for each environment (OS, Application, Offline).</p>
 */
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