# CarLauncher Pro

Proyecto Android Studio en Kotlin para una radio Android de coche, orientado a pantalla horizontal 1024×600 y Android 11 o superior.

## Compilación

- Abrir `CarLauncherPro` en Android Studio.
- JDK 17, Android SDK 35 y Android Gradle Plugin 8.7.3.
- `applicationId`: `com.carlauncherpro`.
- `minSdk`: 26 · `targetSdk`: 35 · `compileSdk`: 35.
- Gradle 8.9, definido en `gradle/wrapper/gradle-wrapper.properties`.
- Incluye `gradlew` y `gradlew.bat` de arranque: descargan Gradle 8.9 desde el sitio oficial la primera vez que se ejecutan. No incluyen `gradle-wrapper.jar`; el entorno de generación no tenía acceso a Internet para descargarlo. También necesitas Android SDK 35 y conexión para resolver dependencias Maven. Este ZIP no se ha compilado aquí.

## Interfaz y escritorios (revisión 14-12-2026)

Secciones Inicio, Mapa, Música, Coche, Voz y Ajustes. Los seis perfiles visuales seleccionables aplican ahora su paleta a fondos, paneles, títulos de sección, botones, campos y navegación; Inicio conserva una composición diferenciada por estilo:

1. Simpsons: estética cartoon original, sin personajes ni recursos protegidos.
2. Espacio.
3. Piezas de motor.
4. Automoción.
5. Femenina.
6. Personalizable con fotografía propia.

La aplicación permite elegir fondo fotográfico, lanzar apps, seleccionar música local/USB, abrir Google Maps/Waze, gestionar mantenimiento y configurar OBD2.

## Escritorios y widgets

Hay tres escritorios independientes (Inicio, Multimedia y Vehículo), cada uno con su propia selección, orden y tamaños de widgets. Se puede cambiar de escritorio con los selectores o con un gesto horizontal sobre el área libre del escritorio. Mantén pulsado un widget y arrástralo sobre otro para reordenarlo; el menú de pulsación larga permite mover, quitar y alternar los tamaños compacto, ancho y alto. Los valores dinámicos de reloj, fecha, velocidad GPS, CANBUS y estado del vehículo se refrescan mientras la pantalla está abierta. La velocidad requiere permiso y señal GPS. Estos son widgets internos del launcher, no Android AppWidgets de terceros.

## Asistente de voz offline

1. Abre la pestaña **Voz**.
2. El modelo `vosk-model-small-es-0.42` está incluido en `assets` y se copia al almacenamiento privado en el primer inicio; espera el aviso de instalación antes de activar la escucha.
3. Pulsa **Personalizar asistente y comandos** para cambiar nombre, frase de activación, preferencia de voz TTS, personalidad y alias.
4. Pulsa **Activar escucha continua** y concede el permiso de micrófono. Android mostrará una notificación persistente mientras el servicio de primer plano esté activo.
5. Di la frase configurada y, después, el comando. Se normalizan signos y acentos en la frase de activación (por ejemplo, “Hola, coche” y “hola coche”). Para detenerlo, pulsa **Detener escucha continua**.

Los alias se escriben como `frase personalizada = acción`, uno por línea. Ejemplo: `pon mi música = música`.

La escucha Vosk funciona localmente con el modelo incluido. El reconocimiento bajo demanda de Android se mantiene como alternativa. Las voces españolas de salida proceden del motor TTS instalado; la app no incorpora paquetes de voz independientes y no fuerza una voz masculina/femenina si el motor no la identifica. La entrada del micrófono jack depende del encaminamiento del firmware. El funcionamiento continuo, el jack y el consumo deben validarse en la radio real.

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


## Funciones añadidas: mapa offline, Hiworld y multimedia externa

### Mapa offline y avisos propios

- Importa un archivo **MBTiles raster** (PNG/JPEG/WebP) desde la pantalla Mapa. El fichero se copia al almacenamiento privado de la app y se vuelve a abrir al entrar de nuevo en esa pantalla.
- Pulsa **Centrar GPS** y concede permiso de ubicación. El visor usa GPS o ubicación de red según el permiso concedido; permite desplazar el mapa y cambiar zoom.
- Importa un **GeoJSON FeatureCollection** con geometrías `Point`. Cada punto debe incluir `properties.name` y `properties.type` (o `category`). Ejemplos de tipos: `resalto`, `radar`, `peligro`, `obras`.
- Cuando la ubicación entra en un radio de 500 metros de un punto importado, el asistente anuncia el aviso una vez por aproximación.
- El proyecto no incluye cartografía ni datos de radares/obstáculos. Debes aportar MBTiles y GeoJSON obtenidos legalmente y mantenerlos actualizados.
- Esta implementación es un visor offline raster con avisos por proximidad; **no calcula rutas giro a giro sin conexión** y no es una integración MapLibre.

### Hiworld CANBUS

- La app escucha en modo pasivo una lista de acciones broadcast candidatas utilizadas en integraciones aftermarket Hiworld/TEYES y muestra los extras recibidos sin alterarlos.
- Si un firmware emite campos con nombres habituales como `rpm`, `speed`, `gear`, `doors` o `reverse`, se muestran como señales identificadas por nombre.
- Las acciones son candidatas, no una API confirmada para todos los firmwares. Si la radio no emite esos broadcasts, el contador permanecerá a cero. No se abre UART ni se invoca un servicio de sistema privado y no se transmiten órdenes CAN.
- No se asignan significados a tramas binarias desconocidas. La compatibilidad real debe confirmarse en la unidad Hiworld concreta.

### Control multimedia externo

- En Música, pulsa **Autorizar control multimedia** y activa el acceso de notificaciones para CarLauncher Pro en Android.
- La app consulta sesiones Android `MediaSession` activas y ofrece anterior, reproducir, pausa y siguiente.
- Solo controla aplicaciones que publiquen una sesión multimedia compatible; algunas apps/radios no exponen controles externos.

## Verificación

Este entorno no dispone de Android SDK ni puede resolver `services.gradle.org`, por lo que no se ha podido ejecutar `assembleDebug`. La comprobación de Kotlin local solo detecta errores sintácticos y no equivale a compilar el proyecto Android. Compila en Android Studio con JDK 17, SDK 35 y conexión a Maven/Gradle.


## Escritorios, widgets y asistente español
- La pantalla principal ofrece seis composiciones visuales distintas.
- Hay tres escritorios independientes (Inicio, Multimedia y Vehículo).
- Los widgets se pueden seleccionar por escritorio, ordenar mediante pulsación larga, cambiar entre formato compacto/amplio y eliminar.
- El modelo Vosk `small-es-0.42` está incluido en `app/src/main/assets` y se copia al almacenamiento privado al primer arranque. Reserva aproximadamente 60 MB adicionales en el almacenamiento interno de la aplicación.
- Las voces de salida son las instaladas en el motor TTS de Android. En Ajustes de voz se puede seleccionar una voz española concreta y escuchar una prueba. La disponibilidad de voces femeninas/masculinas depende de los paquetes instalados en la radio.
- La escucha permanente necesita permiso de micrófono y que el firmware permita mantener el servicio en primer plano.
