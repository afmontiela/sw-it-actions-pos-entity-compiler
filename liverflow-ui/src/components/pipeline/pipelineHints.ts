/**
 * Textos de apoyo del diagrama, escritos para quien opera el flujo
 * y no para quien mantiene el código.
 */
export const PIPELINE_HINTS = {
  gcs: "Aquí llega el archivo que se va a procesar.",
  bigQuery: "Aquí llegan los datos de la consulta que se va a procesar.",
  orchestrator:
    "Comprueba que la cantidad de registros cuadre con lo esperado y reparte el archivo en bloques.",
  parserModule:
    "Revisa el archivo por bloques: separa lo que viene bien escrito y guarda lo que cambió. Si hay varios bloques, cada uno avanza por su propio camino.",
  telemetry:
    "Revisa que los datos de este bloque vengan bien escritos y aparta los que no se pueden usar.",
  persistence:
    "Guarda los cambios de este bloque. Lo que ya estaba igual no se vuelve a enviar.",
  summary:
    "Resume los bloques que no alcanzan a verse uno por uno en el diagrama.",
  messagingModule:
    "Manda a Estate Manager la información ya lista y espera su respuesta para saber si la aceptó.",
  request: "Prepara la información que se envía a Estate Manager.",
  response: "Muestra si Estate Manager aceptó el envío o lo rechazó.",
  estateManager:
    "Es el sistema que recibe la información y contesta si la aceptó.",
} as const;
