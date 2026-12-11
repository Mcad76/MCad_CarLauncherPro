# Asistente de voz CarLauncher Pro

## Componentes

- `SpeechRecognizer` Android: reconocimiento bajo demanda.
- `TextToSpeech`: respuestas en español y selección de una voz española instalada cuando el motor ofrece una voz etiquetada como femenina/masculina.
- `VoskWakeService`: servicio de primer plano con captura PCM mono a 16 kHz, modelo local Vosk y detección de frase configurable.
- `RadioCanBusMonitor`: no forma parte del asistente; recibe el estado y los datos CAN que la radio emite.

## Instalar modelo offline

Desde la pestaña Voz, importar un ZIP de modelo español compatible con Vosk. Modelo compacto recomendado: [vosk-model-small-es-0.42.zip](https://alphacephei.com/vosk/models/vosk-model-small-es-0.42.zip), 39 MB. Los modelos pequeños están orientados a móviles; Vosk estima unos 300 MB de RAM durante ejecución. El ZIP se extrae en el almacenamiento privado de la app y se comprueba la presencia de `conf/` y de los directorios acústicos. El límite de extracción es 300 MB.

El modelo no se distribuye dentro del proyecto. Sin modelo, la escucha continua no arranca. Una vez importado, activar el servicio desde la actividad visible. La notificación persistente indica que el micrófono está activo.

## Frase y comandos

La frase inicial es `Hola, coche`, editable. Tras reconocerla, el servicio espera el siguiente segmento de voz y entrega el texto al intérprete de comandos de CarLauncher.

Los alias se configuran como `frase = acción`, uno por línea. Las acciones deben ser órdenes que el intérprete ya conozca (música, navegación, pausa, siguiente, anterior, diagnóstico, mantenimiento, ajustes, temas, etc.).

## Limitaciones

- La selección de entrada de micrófono depende de AudioPolicy/firmware. La app no puede obligar a Android a usar el jack externo.
- El fabricante puede restringir los servicios de micrófono en segundo plano.
- El modelo Vosk y el reconocimiento continuo necesitan validación en el hardware A7 de 2 GB RAM.
- No se realizan acciones peligrosas del vehículo ni se escriben comandos arbitrarios al bus CAN.
