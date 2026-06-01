package org.poscompiler.user.mapper;

import org.poscompiler.user.dto.LayoutUserDTO;
import org.poscompiler.user.exception.InvalidUserDataException;

/**
 * Utility mapper for converting a String array (from CSV parsing) into a {@link LayoutUserDTO}.
 * <p>Each index in the array corresponds to a specific field as defined by the CSV layout.</p>
 */
public class LayoutUserDTOMapper {

    /**
     * Converts a String array from CSV parsing into a populated {@link LayoutUserDTO}.
     * <p>Array indices correspond to CSV column positions as defined by the input layout.</p>
     *
     * @param values the String array with exactly 15 elements from the CSV row
     * @return a fully populated {@link LayoutUserDTO}
     */
    public static LayoutUserDTO fromStringArray(String[] values) {
        if (values == null || values.length < 15) {
            throw new InvalidUserDataException("Array must have 15 elements");
        }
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
