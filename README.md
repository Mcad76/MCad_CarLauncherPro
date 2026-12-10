# CarLauncher Pro — proyecto Android Studio

## Qué contiene esta entrega

Proyecto Android nativo en Kotlin, orientado a radios Android 11 o posteriores. No se adjunta una APK: esta entrega contiene el código fuente para abrirlo y compilarlo en Android Studio.

### Funciones incluidas en el código

- Actividad que se registra como aplicación normal y como posible pantalla HOME/launcher.
- Interfaz adaptable con tres secciones: Inicio, Música y Vehículo.
- Seis apariencias base seleccionables: Cartoon original (sin recursos oficiales de Los Simpson), Espacial, Piezas de motor, Automoción, Femenino y Personalizado.
- Tres escritorios seleccionables.
- Aplicaciones instaladas: consulta de actividades de launcher y apertura de la aplicación elegida.
- Accesos a navegación mediante Google Maps o intent geográfico, y marcador telefónico.
- Reconocimiento de voz bajo demanda en español con `SpeechRecognizer` del sistema y respuesta mediante `TextToSpeech`.
- Comandos básicos de voz para navegar por las secciones, abrir mapas/aplicaciones, cambiar tema y controlar la reproducción.
- Biblioteca de audio mediante MediaStore.
- Selección de archivos de audio individuales o múltiples, incluidos archivos accesibles desde USB mediante el selector SAF de Android.
- Reproducción local mediante MediaPlayer, con pausa, siguiente y anterior.
- Selección y aplicación de fotografía como fondo con permiso persistente de lectura.
- Registro local de revisiones de mantenimiento (concepto, fecha y kilometraje) mediante almacenamiento privado de la aplicación.
- Cliente OBD2 Bluetooth clásico para adaptadores ELM327 SPP emparejados: conexión, desconexión y lectura de RPM, temperatura de refrigerante, velocidad y tensión mediante comandos de consulta.
- Configuración CANBUS/OBD-II dentro de la app: perfiles de vehículo guardados, selección de protocolo ELM327 (automático, J1850, ISO 9141, KWP, ISO 15765 CAN 11/29 bit a 250/500 kbit/s y J1939), cabecera TX y filtro RX opcionales, e importación/exportación JSON de perfiles.
- El protocolo seleccionado se envía al ELM327 al conectar. Si no hay adaptador, no inventa lecturas.

## Compatibilidad y compilación

- Android mínimo: API 26 (Android 8), diseñado para pruebas desde Android 11.
- `compileSdk`: 35.
- `targetSdk`: 32.
- JDK: 17.
- Android Gradle Plugin: 8.7.3.
- Kotlin Android plugin: 2.0.21.
- Gradle indicado en `gradle/wrapper/gradle-wrapper.properties`: 8.9.
- Dependencia AndroidX Core KTX: 1.15.0.

### Abrir

1. Descomprime el ZIP.
2. En Android Studio selecciona **Open** y abre la carpeta `CarLauncherPro`.
3. Espera a que Gradle sincronice y descarga los componentes SDK que solicite.
4. Selecciona la configuración `app`.
5. Ejecuta **Build > Build Bundle(s) / APK(s) > Build APK(s)**.
6. La APK de depuración debería generarse en `app/build/outputs/apk/debug/`.

El ZIP contiene `gradle-wrapper.properties`, pero no incluye `gradle-wrapper.jar` ni los scripts `gradlew`. Abre el proyecto desde Android Studio y deja que el IDE configure/ejecute Gradle; si necesitas wrapper autónomo, genéralo desde Android Studio/Gradle con `gradle wrapper`.

## Limitaciones que siguen pendientes

Esta es una base funcional ampliada, no una versión final validada en la radio del vehículo. No se debe confundir una pantalla informativa o una interfaz preparada con una integración real de hardware.

- **Voz:** funciona bajo demanda, al pulsar HABLAR. Usa el proveedor de reconocimiento instalado en Android; no garantiza reconocimiento offline. No incorpora palabra de activación permanente «Hola, coche», servicio de escucha continua ni motor Vosk. La disponibilidad del micrófono externo depende de cómo el firmware enrute el jack a Android.
- **Temas:** son seis paletas de color y no seis paquetes gráficos completos. El tema Cartoon es original y no incluye personajes ni recursos oficiales de Los Simpson.
- **Música:** reproduce archivos locales y archivos que Android permita seleccionar. No implementa catálogo online universal, Spotify SDK ni control garantizado de cualquier sesión Bluetooth. El audio Bluetooth se gestiona por Android/radio.
- **USB:** la selección SAF depende de que el firmware y el explorador de documentos expongan el dispositivo USB.
- **Mantenimiento:** el registro se guarda localmente, pero todavía no hay cálculo automático de vencimientos, sincronización por kilometraje ni notificaciones programadas.
- **OBD2/CANBUS:** el selector configurable envía el protocolo seleccionado al adaptador ELM327 SPP y permite guardar perfiles de vehículo, cabecera CAN TX, filtro RX e importar/exportar perfiles JSON. El lector continúa consultando únicamente PIDs OBD-II estándar de solo lectura. No incluye aún DTC ni decodificadores propietarios para ABS, airbag, climatización, puertas o confort. El perfil no garantiza compatibilidad con el CANBUS propietario de la radio. No se ha probado con un ELM327 real ni con el SEAT Altea XL; hay adaptadores clonados que pueden fallar o responder de forma incompleta.
- **Navegación:** abre Google Maps o una aplicación compatible; no incluye motor de navegación offline, cartografía propia, avisos de radares/badenes ni tráfico en tiempo real.
- **Widgets:** los paneles actuales son accesos e información básica, no widgets redimensionables.
- **Mandos del volante, climatizador, radio FM, cámaras y ADAS:** requieren comprobar eventos y APIs específicos del firmware; no se envían órdenes al vehículo.
- **Pruebas:** no se ha podido ejecutar una compilación Android ni probar la aplicación en el hardware del usuario desde este entorno. La compilación debe verificarse en Android Studio.

## Prueba inicial en la radio

1. Instala la APK de depuración generada por Android Studio.
2. Abre CarLauncher Pro y concede permisos de micrófono y almacenamiento cuando los solicite.
3. Pulsa HABLAR y prueba «abre navegación», «música», «aplicaciones», «espacio», «femenino» o «cambia tema».
4. En Música, pulsa «Escanear biblioteca interna» o «Abrir USB».
5. En Vehículo, comprueba que OBD2 aparece como no conectado hasta disponer de adaptador.
6. Para probar OBD2, empareja primero el ELM327 desde Ajustes Android (PIN habitual indicado por el fabricante del adaptador), abre Vehículo > Diagnóstico OBD2 y selecciónalo en la lista. El adaptador debe ser Bluetooth clásico SPP; los ELM327 BLE/Wi-Fi no son compatibles con este módulo.
7. Pulsa HOME y selecciona CarLauncher Pro si el firmware permite elegir un launcher predeterminado.

No se garantiza que el fabricante permita sustituir el launcher de fábrica.


## Mantenimiento (avance)
El módulo guarda revisiones localmente y permite registrar fecha/kilometraje anterior y próximo vencimiento. No aplica intervalos automáticos porque dependen de la motorización y del plan de mantenimiento oficial. Los avisos automáticos y la integración OBD2 quedan pendientes.


## Correcciones de compilación reportadas
Se corrigió el contexto al generar el nombre del archivo de exportación CANBUS y se retiró `soTimeout` de `BluetoothSocket`, sustituyéndolo por una lectura con espera acotada. Estas correcciones no equivalen a una compilación verificada; compila en Android Studio y comparte el siguiente error completo si aparece.


## SDK objetivo
El proyecto compila contra SDK 35 y declara `targetSdk = 35`. El mínimo sigue siendo Android 8 (API 26), por lo que la radio Android 11 cumple el mínimo técnico de instalación. El cambio de target puede modificar algunos comportamientos del sistema en versiones Android recientes; la interfaz y permisos deben validarse en el dispositivo final.
