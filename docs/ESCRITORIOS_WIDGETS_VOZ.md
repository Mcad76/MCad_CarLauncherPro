# Escritorios, widgets y voz española

## Escritorios y widgets
- Tres escritorios independientes: Inicio, Multimedia y Vehículo.
- Selección de widgets por escritorio; orden mediante pulsación larga; cambio de tamaño compacto/amplio y eliminación.
- Widgets: reloj, fecha, velocidad GPS, multimedia, estado del vehículo, CANBUS, OBD2, accesos, mantenimiento y batería.
- Los widgets muestran datos disponibles; no simulan sensores. La velocidad requiere permiso y señal GPS; CANBUS/OBD2 requieren sus respectivas fuentes.

## Seis estilos
1. Cartoon original: viñeta, amarillo, contornos negros.
2. Espacio: panel de misión y degradados oscuros.
3. Taller mecánico: módulos técnicos y aspecto metálico.
4. Motorsport: bandas rojas y telemetría.
5. Soft Drive: pastel, tarjetas amplias y geometría suave.
6. Personalizado: fotografía propia y color de acento configurable.

## Voz
- El modelo Vosk `vosk-model-small-es-0.42` se incluye en `app/src/main/assets` y se copia al almacenamiento privado de la app en el primer inicio.
- El servicio de escucha offline utiliza el modelo local y la frase de activación configurable.
- Las voces de salida son las que el motor TTS Android tenga instaladas para español. La aplicación permite elegir una voz concreta; no incluye voces humanas TTS independientes porque Android las proporciona mediante su motor/datos de voz.
- La escucha permanente necesita permiso de micrófono, servicio foreground y que el firmware de la radio no mate el servicio.
