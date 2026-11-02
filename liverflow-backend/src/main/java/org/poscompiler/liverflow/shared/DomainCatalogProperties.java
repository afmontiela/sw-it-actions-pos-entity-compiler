package org.poscompiler.liverflow.shared;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.poscompiler.liverflow.shared.core.model.DomainDefinition;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Declarative catalog of unified-commerce domains bound from {@code monitor.domains.*}.
 * Preserves declaration order via {@link LinkedHashMap}. If no entries are bound (for
 * example in slice tests that do not load {@code application.yml}), falls back to the
 * default {@code servicios-retail} domain definition.
 */
@ConfigurationProperties(prefix = "monitor")
public class DomainCatalogProperties {

    public static final DomainDefinition DEFAULT_SERVICIOS_RETAIL = new DomainDefinition(
            "servicios-retail",
            "Servicios Retail",
            "Microservicios de compilación e ingesta de entidades POS hacia Enactor (entity-compiler).",
            List.of(
                    "exrates",
                    "exchangerate",
                    "user",
                    "store",
                    "commercialhierarchy",
                    "letters",
                    "employee",
                    "subbrand"),
            List.of("estate-manager"),
            true);

    private Map<String, DomainEntry> domains = new LinkedHashMap<>();

    public Map<String, DomainEntry> getDomains() {
        return domains;
    }

    public void setDomains(Map<String, DomainEntry> domains) {
        this.domains = domains == null ? new LinkedHashMap<>() : new LinkedHashMap<>(domains);
    }

    public List<DomainDefinition> toDefinitions() {
        if (domains == null || domains.isEmpty()) {
            return List.of(DEFAULT_SERVICIOS_RETAIL);
        }
        List<DomainDefinition> result = new ArrayList<>(domains.size());
        for (Map.Entry<String, DomainEntry> entry : domains.entrySet()) {
            String id = entry.getKey();
            DomainEntry cfg = entry.getValue();
            if (cfg == null) {
                continue;
            }
            String name = (cfg.getName() == null || cfg.getName().isBlank()) ? id : cfg.getName();
            String description = cfg.getDescription() == null ? "" : cfg.getDescription();
            result.add(new DomainDefinition(
                    id,
                    name,
                    description,
                    cfg.getEntities(),
                    cfg.getEndpoints(),
                    cfg.isDefaultDomain()));
        }
        return result.isEmpty() ? List.of(DEFAULT_SERVICIOS_RETAIL) : List.copyOf(result);
    }

    public static class DomainEntry {
        private String name;
        private String description = "";
        private boolean defaultDomain;
        private List<String> entities = List.of();
        private List<String> endpoints = List.of();

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public String getDescription() {
            return description;
        }

        public void setDescription(String description) {
            this.description = description == null ? "" : description;
        }

        public boolean isDefaultDomain() {
            return defaultDomain;
        }

        public void setDefaultDomain(boolean defaultDomain) {
            this.defaultDomain = defaultDomain;
        }

        public List<String> getEntities() {
            return entities;
        }

        public void setEntities(List<String> entities) {
            this.entities = entities == null ? List.of() : List.copyOf(entities);
        }

        public List<String> getEndpoints() {
            return endpoints;
        }

        public void setEndpoints(List<String> endpoints) {
            this.endpoints = endpoints == null ? List.of() : List.copyOf(endpoints);
        }
    }
}
