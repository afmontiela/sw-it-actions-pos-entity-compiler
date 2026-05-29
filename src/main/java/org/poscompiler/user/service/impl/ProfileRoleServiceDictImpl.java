package org.poscompiler.user.service.impl;

import org.poscompiler.user.binding.ProfileRole;
import org.poscompiler.user.service.ProfileRoleService;

import java.util.HashMap;
import java.util.Map;

/**
 * In-memory dictionary implementation of {@link ProfileRoleService}.
 * <p>Provides a hardcoded set of ten profile roles mapping application template IDs
 * (e.g., "00000001") to POS user profile templates (e.g., "SALES", "SUPERVISOR").</p>
 */
public class ProfileRoleServiceDictImpl implements ProfileRoleService {

    private Map<String, ProfileRole> profileRoleMap =
            new HashMap<String, ProfileRole>();

    public ProfileRoleServiceDictImpl() {
        ProfileRole profileRole01 =
                new ProfileRole("00000001 Vendedor",
                        "00000001",
                        "SALES");

        ProfileRole profileRole02 =
                new ProfileRole("00000002 Jefe Piso",
                        "00000002",
                        "SUPERVISOR");

        ProfileRole profileRole03 =
                new ProfileRole("00000003 Jefe Administrativo",
                        "00000003",
                        "SUPERVISOR");

        ProfileRole profileRole04 =
                new ProfileRole("00000004 Recursos Humanos",
                        "00000004",
                        "Por Definir");

        ProfileRole profileRole05 =
                new ProfileRole("00000005 Gerente",
                        "00000005",
                        "Por Definir");

        ProfileRole profileRole06 =
                new ProfileRole("00000006 CAU",
                        "00000006",
                        "Por Definir");

        ProfileRole profileRole07 =
                new ProfileRole("00000007 Soporte",
                        "00000007",
                        "Por Definir");

        ProfileRole profileRole08 =
                new ProfileRole("00000008 Auditoria",
                        "00000008",
                        "Por Definir");

        ProfileRole profileRole09 =
                new ProfileRole("00000009 Caja Auxiliar",
                        "00000009",
                        "Por Definir");

        ProfileRole profileRole10 =
                new ProfileRole("00000010 Caja Principal",
                        "00000010",
                        "Por Definir");

        profileRoleMap.put(profileRole01.getApplicationTemplateId(), profileRole01);
        profileRoleMap.put(profileRole02.getApplicationTemplateId(), profileRole02);
        profileRoleMap.put(profileRole03.getApplicationTemplateId(), profileRole03);
        profileRoleMap.put(profileRole04.getApplicationTemplateId(), profileRole04);
        profileRoleMap.put(profileRole05.getApplicationTemplateId(), profileRole05);
        profileRoleMap.put(profileRole06.getApplicationTemplateId(), profileRole06);
        profileRoleMap.put(profileRole07.getApplicationTemplateId(), profileRole07);
        profileRoleMap.put(profileRole08.getApplicationTemplateId(), profileRole08);
        profileRoleMap.put(profileRole09.getApplicationTemplateId(), profileRole09);
        profileRoleMap.put(profileRole10.getApplicationTemplateId(), profileRole10);
    }

    @Override
    public ProfileRole getProfileRole(String applicationTemplateId) {
        return profileRoleMap.get(applicationTemplateId);
    }
}
