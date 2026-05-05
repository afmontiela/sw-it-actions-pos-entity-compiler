package org.poscompiler.service.impl;

import org.poscompiler.constants.Constants;
import org.poscompiler.dto.LayoutPOS;
import org.poscompiler.model.TimePeriodXML;
import org.poscompiler.model.UserNameXml;
import org.poscompiler.model.UserXML;
import org.poscompiler.service.ProfileRoleService;
import org.poscompiler.service.UserIdGenerator;
import org.poscompiler.service.UserMapper;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

public class LayoutPosUserMapper implements UserMapper {

    private final ProfileRoleService profileRoleService;
    private final UserIdGenerator userIdGenerator;

    public LayoutPosUserMapper(ProfileRoleService profileRoleService) {
        this.profileRoleService = profileRoleService;
        this.userIdGenerator = new RandomUserIdGenerator();
    }

    @Override
    public List<UserXML> map(List<LayoutPOS> records) {
        List<UserXML> users = new ArrayList<>(records.size());
        for (LayoutPOS dto : records) {
            users.add(mapSingle(dto));
        }
        return users;
    }

    private UserXML mapSingle(LayoutPOS dto) {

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
