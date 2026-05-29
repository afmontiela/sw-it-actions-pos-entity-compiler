package org.poscompiler.user.service.impl;

import org.poscompiler.core.Constants;
import org.poscompiler.user.dto.LayoutUserDTO;
import org.poscompiler.user.binding.TimePeriodXML;
import org.poscompiler.user.binding.UserNameXml;
import org.poscompiler.user.binding.UserXML;
import org.poscompiler.user.service.ProfileRoleService;
import org.poscompiler.user.service.UserIdGenerator;
import org.poscompiler.user.service.UserMapper;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Implementation of {@link UserMapper} that converts {@link LayoutUserDTO} records
 * into {@link UserXML} JAXB objects using a {@link ProfileRoleService} for template resolution
 * and a {@link RandomUserIdGenerator} for user ID generation.
 */
public class LayoutPosUserMapper implements UserMapper {

    private final ProfileRoleService profileRoleService;
    private final UserIdGenerator userIdGenerator;

    /**
     * Constructs a LayoutPosUserMapper with the given profile role service.
     *
     * @param profileRoleService the service used to resolve template keys from application template IDs
     */
    public LayoutPosUserMapper(ProfileRoleService profileRoleService) {
        this.profileRoleService = profileRoleService;
        this.userIdGenerator = new RandomUserIdGenerator();
    }

    @Override
    public List<UserXML> map(List<LayoutUserDTO> records) {
        List<UserXML> users = new ArrayList<>(records.size());
        for (LayoutUserDTO dto : records) {
            users.add(mapSingle(dto));
        }
        return users;
    }

    private UserXML mapSingle(LayoutUserDTO dto) {

        UserXML user = new UserXML();

        String userId = userIdGenerator.generate();

        user.setDateTimeActivated(LocalDateTime.now());
        user.setPasswordLastChanged(LocalDateTime.now());
        user.setDisplayName(Constants.DEFAULT_DISPLAY_NAME);
        user.setEmployeeId(userId);
        user.setLocationId(Constants.DEFAULT_LOCATION_ID);
        user.setPassword(Constants.DEFAULT_PASSWORD_HASHED);
        user.setUserId(userId);
        user.setForceChangePassword(false);
        user.setShortId(Constants.PLACE_HOLDER_ENACTOR_OUTPUT);

        // TODO: Cómo construiremos address?
        // user.setAddress(address);

        user.setTimePeriod(createDefaultTimePeriods());

        UserNameXml name = new UserNameXml();
        name.setSurname(dto.getUserName());
        user.setUserName(name);

        String templateKey = profileRoleService
                .getProfileRole(dto.getApplicationTemplateId())
                .getPerfilUserTemplate();
        user.setTemplateKey(templateKey);

        user.setTemplate(false);
        user.setEmailAccountName(Constants.PLACE_HOLDER_ENACTOR_OUTPUT);
        user.setEmailAddress(Constants.PLACE_HOLDER_ENACTOR_OUTPUT);
        user.setEmailPassword(Constants.PLACE_HOLDER_ENACTOR_OUTPUT);

        return user;
    }

    private List<TimePeriodXML> createDefaultTimePeriods() {
        List<TimePeriodXML> periods = new ArrayList<>(7);
        for (int i = 1; i <= 7; i++) {
            TimePeriodXML tp = new TimePeriodXML();
            tp.setDayOfWeek(String.valueOf(i));
            periods.add(tp);
        }
        return periods;
    }
}
