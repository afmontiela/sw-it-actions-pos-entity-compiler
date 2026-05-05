# POS Entity Compiler

A Java project that converts POS Layout CSV files into XML Enactor format.

## Overview

This compiler reads CSV files containing POS (Point of Sale) user layout data and transforms them into validated XML files using an XSD schema. It's designed to process user batch data from various POS roles (Vendedor, Jefe Piso, Gerente, etc.). The schema is based on Enactor format.

## Features

- **CSV to XML Conversion**: Transforms CSV user data into structured XML
- **XSD Validation**: Validates output XML against a user schema
- **JAXB Marshalling**: Uses Jakarta XML Bind for XML generation
- **OpenCSV Integration**: Reliable CSV parsing
- **SOLID Architecture**: Interface-driven design with dependency injection

## Requirements

- Java 21+
- Maven 3.8+

## Build

```bash
mvn clean package
```

## Run

```bash
java -jar pos-entity-compiler-1.0.0.jar <csvPath> <xsdPath> <outputDir>
```

### Example

```bash
java -jar target/pos-entity-compiler-1.0.0.jar "examples/LayoutPOS/00000001 Vendedor/1550515287225.csv" "src/main/resources/schema/user-schema.xsd" "examples/output"
```

## Architecture

### Service Interfaces

| Interface | Responsibility |
|-----------|----------------|
| `CsvReader` | Reads CSV files and returns `List<LayoutPOS>` |
| `UserMapper` | Maps `LayoutPOS` records to `UserXML` models |
| `UserIdGenerator` | Generates unique user IDs |
| `XmlMarshaller` | Marshals `UserBatch` to validated XML |
| `CsvConverter` | Orchestrates the full conversion pipeline |
| `ProfileRoleService` | Maps POS template IDs to Enactor profile roles |

### Implementations

| Class | Interface |
|-------|-----------|
| `OpenCsvReader` | `CsvReader` |
| `LayoutPosUserMapper` | `UserMapper` |
| `RandomUserIdGenerator` | `UserIdGenerator` |
| `JaxbXmlMarshaller` | `XmlMarshaller` |
| `CSVtoXMLService` | `CsvConverter` |
| `ProfileRoleServiceDictImpl` | `ProfileRoleService` |

### Data Flow

```
CSV File → CsvReader → List<LayoutPOS>
                      ↓
              UserMapper (per record)
              ├── UserIdGenerator → unique ID
              ├── ProfileRoleService → template key
              └── DTO fields → UserXML properties
                      ↓
               List<UserXML> → UserBatch
                      ↓
               XmlMarshaller → XSD Validation → XML Output
```

## Project Structure

```
pos-entity-compiler/
├── pom.xml
├── src/main/
│   ├── java/org/poscompiler/
│   │   ├── Main.java                      # Entry point / composition root
│   │   ├── constants/
│   │   │   └── Constants.java             # Shared constants
│   │   ├── dto/
│   │   │   └── LayoutPOS.java             # CSV row DTO
│   │   ├── model/                         # JAXB XML-bound models
│   │   │   ├── UserBatch.java             # Root element (<retail:Batch>)
│   │   │   ├── UserXML.java               # User entity
│   │   │   ├── UserNameXml.java           # Nested name structure
│   │   │   ├── AddressXML.java            # Nested address structure
│   │   │   ├── TimePeriodXML.java         # Weekly schedule periods
│   │   │   ├── UserRoleXML.java           # Role/region mapping
│   │   │   ├── ProfileRole.java           # Template ID → profile mapping
│   │   │   └── LocalDateTimeAdapter.java  # JAXB date adapter
│   │   └── service/
│   │       ├── CsvConverter.java          # Conversion orchestrator interface
│   │       ├── CsvReader.java             # CSV reading interface
│   │       ├── UserMapper.java            # DTO → model mapping interface
│   │       ├── UserIdGenerator.java       # ID generation interface
│   │       ├── XmlMarshaller.java         # XML marshalling interface
│   │       ├── ProfileRoleService.java    # Profile lookup interface
│   │       └── impl/
│   │           ├── CSVtoXMLService.java           # Orchestration
│   │           ├── OpenCsvReader.java             # CSV parsing
│   │           ├── LayoutPosUserMapper.java       # DTO → XML mapping
│   │           ├── RandomUserIdGenerator.java     # ID generation
│   │           ├── JaxbXmlMarshaller.java         # JAXB + XSD validation
│   │           └── ProfileRoleServiceDictImpl.java# Dictionary-based lookup
│   └── resources/
│       └── schema/
│           └── user-schema.xsd            # XML schema for validation
└── examples/
    ├── LayoutPOS/                         # Input CSV files by role
    └── output/                            # Generated XML files
```

## Dependencies

- **Jakarta XML Bind** (4.0.0) - XML processing
- **OpenCSV** (5.7.1) - CSV parsing
- **Lombok** (1.18.34) - Code generation

# Guía de Importación y Validación de Usuarios

### 1. Importación del XML
Acceda al **Estate Manager** a través del siguiente enlace para cargar el archivo:
* **URL:** [Estate Manager](http://44.239.4.159/WebMaintenance/Layout/Standard/DesktopLayout.layout)
* **Acción:** Diríjase a **File Import** y cargue su archivo XML.

### 2. Verificación de Usuario
Antes de continuar, asegúrese de que el usuario se haya creado correctamente en el sistema:
* En el Estate Manager, vamos a la sección **Users**.
* Buscamos y confirmamos que el usuario definido en el XML aparece en la lista.

### 3. Sincronización en Data Broadcaster
Una vez verificado el usuario, debemos propagar los datos a las terminales:
1.  Vamos a **Data Broadcaster** y seleccionamos **User & Employees**.
2.  Configuramos en Predefined Broadcast lo siguiente: `Predefined Broadcast > New build All static data`.
3.  Ponemos en `Changes Since Date/Time` una fecha de un día anterior.
4.  Damos clic en submit
5.  Ahora en la pantalla Targets seleccionamos en Send To: `Send To > Regions`.
4.  Seleccionamos las regiones: **Mexico** y **United Kingdom**.
5.  Damos clic en submit
5.  **Nota:** Esperamos hasta que el estado muestre **2 / 6** para confirmar que el proceso terminó.

### 4. Prueba Final en Terminal (WebPos)
Para validar que el acceso funciona en el destino final:
* **URL:** [Terminal WebPos](http://44.239.4.159:39870/WebPos/HTMLPos/index.html)
* **ID de Terminal:** `0261-MPOS-AXL`
* **Acción:** En la pantalla de inicio, ingrese el **usuario y contraseña** que creamos en el XML.

Puede pasar que al hacer pruebas en la terminal POS no funcione, para solucionarlo basta con borrar las cookies del 
navegador y volver a intentarlo.

> **Resultado esperado:** Si logramos iniciar sesión, el proceso se considera exitoso.