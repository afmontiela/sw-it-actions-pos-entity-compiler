package org.poscompiler.core.factory;

import org.poscompiler.core.service.*;
import org.poscompiler.core.service.impl.CSVtoXMLService;
import org.poscompiler.core.service.impl.OpenCsvReader;
import org.poscompiler.user.binding.UserBatch;
import org.poscompiler.user.dto.LayoutUserDTO;
import org.poscompiler.user.service.ProfileRoleService;
import org.poscompiler.user.service.UserMapper;
import org.poscompiler.user.service.impl.LayoutPosUserMapper;
import org.poscompiler.user.service.impl.ProfileRoleServiceDictImpl;
import org.poscompiler.user.service.impl.UserBatchMapper;

public abstract class ConverterFactory {

    public static CsvConverter createUserConverter() {
        XmlMarshaller<UserBatch> marshaller = MarshallerFactory.createUserMarshaller();
        ProfileRoleService profileService = new ProfileRoleServiceDictImpl();
        UserMapper userMapper = new LayoutPosUserMapper(profileService);
        BatchMapper<LayoutUserDTO, UserBatch> batchMapper = new UserBatchMapper(userMapper);
        CsvReader<LayoutUserDTO> reader = new OpenCsvReader();
        return new CSVtoXMLService(reader, batchMapper, marshaller);
    }

}