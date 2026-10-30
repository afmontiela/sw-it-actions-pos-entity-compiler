import type { Config } from "tailwindcss";

/**
 * ⚠️ Tailwind v4 — este archivo está INTENCIONALMENTE casi vacío.
 *
 * En Tailwind v4 toda la configuración de theming (tokens, colores, shadows,
 * radius, fonts, animations, gradients) vive en `src/index.css` dentro de un
 * bloque `@theme { ... }` + `@layer utilities { ... }`. El plugin
 * `@tailwindcss/vite` NO carga este archivo JS por default.
 *
 * Para modificar la paleta:
 *   → Edita `src/index.css`, bloques `@theme` (colores/radius/shadows) y
 *     `@layer utilities` (gradientes).
 *
 * NO reintroduzcas la vieja config v3 (`theme.extend.colors = {...}`) acá;
 * Tailwind v4 la ignora silenciosamente y la UI se renderiza blanco plano
 * sin generar un solo warning.
 */
const config: Config = {
  content: ["./index.html", "./src/**/*.{ts,tsx}"],
};

export default config;
