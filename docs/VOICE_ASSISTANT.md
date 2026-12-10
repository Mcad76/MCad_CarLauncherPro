# Asistente de voz — estado de esta versión

## Implementado
- Botón HABLAR que inicia una sesión de `SpeechRecognizer`.
- Idioma solicitado: español de España (`es-ES`).
- Interpretación local de un conjunto limitado de órdenes mediante coincidencia de texto.
- Respuesta hablada con `TextToSpeech`.
- Permiso de micrófono solicitado en tiempo de ejecución.

## No implementado
- Palabra de activación «Hola, coche».
- Escucha continua en segundo plano.
- Reconocimiento offline garantizado o motor Vosk integrado.
- Perfiles de personalidad/voz descargables.
- Despachador modular de acciones, confirmación contextual y bloqueo por velocidad.
- Comandos universales para cualquier aplicación o hardware.

`SpeechRecognizer` puede delegar el reconocimiento en servicios externos del dispositivo. La ruta de audio del micrófono jack depende del firmware y debe probarse físicamente. No se debe anunciar control manos libres permanente hasta validar esas condiciones.
