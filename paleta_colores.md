# Paleta de Colores - Enactor Local Dev Launcher

Este documento detalla la guía de estilos visuales y la paleta de colores oficial utilizada en el frontend de la aplicación. El diseño visual está inspirado en la identidad de marca de **Liverpool** (tonos burdeos/guinda) complementado con una interfaz moderna y futurista basada en *Glassmorphism* para el tema oscuro.

---

## 1. Colores de Marca (Liverpool Burgundy & Acentos)

Estos colores forman la identidad principal de la aplicación. Se utilizan en elementos clave como la barra de navegación, botones principales, loaders y elementos destacados de la marca.

| Color | Muestra | Hexadecimal | Definición en Flutter | Uso Común |
| :--- | :---: | :--- | :--- | :--- |
| **Liverpool Burgundy** | <span style="color:#752458;">■</span> | `#752458` | `Color(0xFF752458)` | Identidad primaria, botones de acción principal, loaders. |
| **Burgundy Oscuro** | <span style="color:#501239;">■</span> | `#501239` | `Color(0xFF501239)` | Estados presionados o sombreados de componentes primarios. |
| **Burgundy Claro** | <span style="color:#9E3A79;">■</span> | `#9E3A79` | `Color(0xFF9E3A79)` | Resaltados, bordes activos y elementos interactivos secundarios. |
| **Accent Orange** | <span style="color:#E94B35;">■</span> | `#E94B35` | `Color(0xFFE94B35)` | Botones de llamada a la acción secundaria y acentos de diseño. |
| **Shaded Magenta** | <span style="color:#8C2B6A;">■</span> | `#8C2B6A` | `Color(0xFF8C2B6A)` | Gradientes y tonos medios de Liverpool Burgundy. |

---

## 2. Fondos y Superficies (Glassmorphism & Tema Oscuro)

La aplicación utiliza un tema predominantemente oscuro con efectos translúcidos (efecto cristal) que proporciona una apariencia moderna y premium.

| Color | Muestra | Hexadecimal | Definición en Flutter | Uso Común |
| :--- | :---: | :--- | :--- | :--- |
| **Gradiente Start** | <span style="color:#0F0E13;">■</span> | `#0F0E13` | `Color(0xFF0F0E13)` | Color de inicio del gradiente del fondo general. |
| **Gradiente End** | <span style="color:#1B1822;">■</span> | `#1B1822` | `Color(0xFF1B1822)` | Color de fin del gradiente del fondo general. |
| **Surface Color** | <span style="color:#1E1A27;">■</span> | `#1E1A27` | `Color(0xFF1E1A27)` | Fondo base de las tarjetas de módulos (Cards). |
| **Surface Border** | <span style="color:#382E47;">■</span> | `#382E47` | `Color(0xFF382E47)` | Bordes sutiles y divisores para emular el efecto cristal. |

---

## 3. Colores de Estado (Feedback)

Utilizados para comunicar de manera clara y rápida el estado de las validaciones, tareas y configuraciones.

| Estado | Muestra | Hexadecimal | Definición en Flutter | Uso Común |
| :--- | :---: | :--- | :--- | :--- |
| **Éxito (Success)** | <span style="color:#34C759;">■</span> | `#34C759` | `Color(0xFF34C759)` | Mensajes de "Ya configurado", checks de tareas completadas y éxitos del log. |
| **Advertencia (Warning)** | <span style="color:#FF9F0A;">■</span> | `#FF9F0A` | `Color(0xFFFF9F0A)` | Requisitos en estado pendiente, advertencias en diálogos. |
| **Error / Peligro** | <span style="color:#FF453A;">■</span> | `#FF453A` | `Color(0xFFFF453A)` | Botón desinstalar, errores críticos, estados de "No configurado". |
| **Información (Info)** | <span style="color:#0A84FF;">■</span> | `#0A84FF` | `Color(0xFF0A84FF)` | Mensajes informativos adicionales y tips. |

---

## 4. Tipografía y Textos

La tipografía se adapta dinámicamente según la luminosidad (modo claro / oscuro) del sistema para garantizar el máximo contraste y legibilidad.

### Modo Oscuro (Predeterminado)
*   **Texto Principal:** `#F4F4F6` (`Color(0xFFF4F4F6)`) — Títulos principales y textos de alto contraste.
*   **Texto Secundario:** `#A19EAB` (`Color(0xFFA19EAB)`) — Descripciones cortas y etiquetas secundarias.
*   **Texto Muted (Apagado):** `#747080` (`Color(0xFF747080)`) — Pistas de campos de texto y elementos deshabilitados.

### Modo Claro
*   **Texto Principal:** `#221120` (`Color(0xFF221120)`)
*   **Texto Secundario:** `#6B586A` (`Color(0xFF6B586A)`)
*   **Texto Muted (Apagado):** `#9D8A9C` (`Color(0xFF9D8A9C)`)

---

## 5. Implementación en Código

Toda la paleta está centralizada y disponible de manera global dentro de la clase `AppTheme` en el archivo [app_theme.dart](file:///Users/ricarrilloh/Documents/Proyectos/Launcher%20POS%20Enactor/app/launcher_enactor_local_dev/lib/theme/app_theme.dart). 

Para utilizar cualquiera de estos colores en las vistas de Flutter, se accede a ellos estáticamente:
```dart
// Ejemplo de uso en un contenedor:
Container(
  decoration: BoxDecoration(
    color: AppTheme.surfaceColor,
    border: Border.all(color: AppTheme.surfaceBorderColor),
  ),
  child: Text(
    'Ejemplo',
    style: TextStyle(color: AppTheme.textPrimary(context)),
  ),
);
```
