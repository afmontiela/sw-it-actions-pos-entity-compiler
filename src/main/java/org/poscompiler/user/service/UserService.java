package org.poscompiler.user.service;

public interface UserService {
    String buildUsersFromCSVtoXML(String csvPath, String xsdPath, String outputDir, boolean shouldPost);
}
