# CarLauncher Pro

Proyecto Android Studio en Kotlin para una radio Android de coche, orientado a pantalla horizontal 1024×600 y Android 11 o superior.

## Compilación

- Abrir `CarLauncherPro` en Android Studio.
- JDK 17, Android SDK 35 y Android Gradle Plugin 8.7.3.
- `applicationId`: `com.carlauncherpro`.
- `minSdk`: 26 · `targetSdk`: 35 · `compileSdk`: 35.
- Gradle 8.9, definido en `gradle/wrapper/gradle-wrapper.properties`.
- Incluye `gradlew` y `gradlew.bat` de arranque: descargan Gradle 8.9 desde el sitio oficial la primera vez que se ejecutan. No incluyen `gradle-wrapper.jar`; el entorno de generación no tenía acceso a Internet para descargarlo. También necesitas Android SDK 35 y conexión para resolver dependencias Maven. Este ZIP no se ha compilado aquí.

## Interfaz

Secciones Inicio, Mapa, Música, Coche, Voz y Ajustes. Seis perfiles visuales seleccionables:

1. Simpsons: estética cartoon original, sin personajes ni recursos protegidos.
2. Espacio.
3. Piezas de motor.
4. Automoción.
5. Femenina.
6. Personalizable con fotografía propia.

La aplicación permite elegir fondo fotográfico, lanzar apps, seleccionar música local/USB, abrir Google Maps/Waze, gestionar mantenimiento y configurar OBD2.

## Asistente de voz offline

1. Abre la pestaña **Voz**.
2. Pulsa **Personalizar asistente y comandos** para cambiar nombre, frase de activación, preferencia de voz TTS, personalidad y alias.
3. Importa un ZIP de un modelo Vosk español compatible. Debe contener una carpeta de modelo con `conf/` y los ficheros acústicos (`am/`, `graph/`, etc.). No selecciones un ZIP cualquiera de audio.
4. Pulsa **Activar escucha continua**. Android mostrará una notificación persistente mientras el micrófono esté activo.
5. Di la frase configurada y, después, el comando. Para detenerlo, pulsa **Detener escucha continua**.

Los alias se escriben como `frase personalizada = acción`, uno por línea. Ejemplo: `pon mi música = música`.

El modelo acústico no está incluido porque ocupa decenas de megabytes y debe elegirse/descargarse por separado. La escucha usa Vosk local una vez importado. El reconocimiento bajo demanda de Android se mantiene como alternativa. La entrada del micrófono jack depende del encaminamiento de audio del firmware, y el servicio debe validarse en la radio real.

## CANBUS integrado de la radio XY-AUTO

La configuración conocida de esta unidad se conserva como:

- Firmware `D02022HA16_AHD_00012_V009_HIFI`.
- CAR AUDIO `B7.3.7 (X2)`.
- CAN Pro `V9.0.6 (connect)`.
- Grupo `assat / Santana / POLO / LaVida`.
- MCU1 `4.4 (X2)`.

La app inspecciona propiedades del sistema y la presencia de paquetes XY-AUTO/host CAN. Además, escucha los broadcasts documentados por algunas generaciones del software XY-AUTO para conocer el estado de conexión y observar tramas cuando se emiten:

- `xy.auto.canbus.connectionsta` — extra boolean `connectionsta`.
- `xy.auto.canbus.rxpduses` — extra byte[] `rxpduses`.
- `xy.auto.canbus.txpduses` — extra byte[] `txpduses`.
- `canbus.intent.action.msg.tx2.rx2` — extra byte[] `canbus_data2`.
- Lectura opcional de `Settings.System.Canset_User` para recuperar el ID del perfil seleccionado por el firmware.

El monitor de trazas se activa y desactiva manualmente desde la pantalla Coche/Ajustes mediante `com.xygala.canbus.printdata` (extra boolean `isStart`). No se activa al iniciar la app. En determinadas versiones las tramas RX solo se emiten cuando hay errores o se activa depuración; un contador a cero no significa que el CAN esté desconectado. La comunicación Binder directa con `canbus_service`/`ICanbusService` y el decodificador de señales por modelo de coche requieren confirmar la versión/API exacta del firmware. No se muestran valores ficticios.

El botón **Abrir configuración CANBUS original** intenta abrir la aplicación del fabricante si está instalada y visible.

## CANBUS integrado y OBD2 no son lo mismo

- **CANBUS integrado**: decodificador de la radio y su MCU; requiere la interfaz XY-AUTO concreta.
- **OBD2 externo**: cliente ELM327 Bluetooth para PIDs estándar; requiere adaptador emparejado.

Los perfiles ELM327 no cambian la configuración del decodificador CANBUS de fábrica.

## Funciones aún dependientes de hardware o integración adicional

- Lectura y decodificación completa de señales del vehículo (puertas, climatización, mandos, velocidad, etc.).
- Motor de mapas offline y alertas propias de carretera/tráfico.
- Integración multimedia con apps que no expongan MediaSession/intents.
- Widgets avanzados, escritorios redimensionables y catálogo completo de iconos/sonidos.

Consulta `PROJECT_STATUS.txt` para el estado y las limitaciones técnicas.
