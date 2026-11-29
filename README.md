# SMB-VIDEO-PLAYER

Aplicación Android TV mínima para navegar recursos SMB2/SMB3, guardar carpetas favoritas y reproducir vídeo directamente desde la red local.

## Estado actual

Esqueleto funcional compilable con:

- Login sólo con IP/nombre y contraseña opcional.
- Descubrimiento automático de recursos compartidos después de autenticar.
- Selector de recurso sólo cuando el servidor tiene más de uno.
- Sesión persistente: después del primer acceso correcto no se vuelve a mostrar el login al abrir la app.
- Contraseña cifrada con AES-GCM y una clave protegida por Android Keystore.
- Cuadrícula de 4 columnas dentro del panel de directorios, con las carpetas primero y el icono junto al texto.
- Los vídeos en “Continuar viendo” aparecen arriba, con vista previa del último fotograma y barra de progreso; se guarda la posición cada 5 segundos y al salir, y la miniatura se refresca cada minuto.
- Los vídeos que alcanzan el 90% se eliminan automáticamente de “Continuar viendo”.
- Si un vídeo de “Continuar viendo” ya no existe en el NAS, se avisa y se elimina la entrada.
- Los favoritos aparecen debajo, separados por una barra horizontal y con estrella a la izquierda del icono de carpeta.
- La ruta comparte una única fila con los botones de favorito, recargar y cambiar conexión; no hay botón de subir.
- Los archivos y directorios ocultos no se muestran.
- Una única línea superior muestra la ruta desde el recurso compartido, sin la IP.
- `Cambiar conexión` es un icono rojo con borde y pide confirmación.
- Atrás en la raíz abre la modal de salida con el foco en el botón de confirmar.
- El loader aparece como una fila dentro de la lista de navegación, sin ocultar “Continuar viendo” ni los favoritos.
- Solo se listan carpetas y vídeos reproducibles (MP4, M4V y MKV); el resto de archivos no se muestra.
- Al entrar en una carpeta, el foco se coloca en el primer elemento de la nueva lista.
- Navegación pensada para D-pad en cuatro direcciones, OK, Atrás y Menú.
- El botón Atrás sube un directorio; en la raíz sale de la app.
- Reproducción MP4 y MKV/WebM con Media3/ExoPlayer y aceleración hardware disponible en el dispositivo.
- Fallback de audio AC3/E-AC3 por software para dispositivos sin decodificador o passthrough HDMI; el vídeo sigue usando los decodificadores del sistema.
- `DataSource` SMB con búfer interno de 512 KB y lectura posicional; no descarga ni copia el archivo completo.
- Los MKV con índices `Cues` al final usan extracción secuencial para evitar bloqueos; la reanudación se realiza mediante puntos de clúster guardados durante la reproducción.
- Sin visor de imágenes, sin Compose, sin React Native y sin FFmpeg/libVLC.

La compilación, el lint, ktlint, detekt y los tests unitarios terminan sin errores. La app ya está instalada en un Chromecast HD físico; falta validar el login y la reproducción contra el NAS real.

## Compilar

Requisitos:

- JDK 17.
- Android SDK con API 35 (y platform-tools para ADB).
- Gradle wrapper incluido (`gradlew.bat`).

### Debug

```powershell
.\gradlew.bat :app:assembleDebug
```

APK generado en:

```text
app/build/outputs/apk/debug/app-debug.apk
```

### Release (optimizada, sin firmar)

```powershell
.\gradlew.bat :app:assembleRelease
```

APK generado en:

```text
app/build/outputs/apk/release/app-release-unsigned.apk
```

La build release usa R8/minify y shrink de recursos. Para instalarla en un dispositivo hay que firmarla con una clave propia.

El APK se compila solo para `armeabi-v7a` (el Chromecast HD es de 32 bits). Si necesitas soportar un dispositivo de 64 bits, añade `"arm64-v8a"` a `abiFilters` en `app/build.gradle.kts`.

## Calidad y documentación

```powershell
# Formato (ktlint): comprobar o aplicar
.\gradlew.bat :app:ktlintCheck
.\gradlew.bat :app:ktlintFormat

# Análisis estático (detekt)
.\gradlew.bat :app:detekt

# Tests unitarios (JUnit)
.\gradlew.bat :app:testDebugUnitTest

# Android Lint
.\gradlew.bat :app:lintDebug
```

La configuración vive en `.editorconfig`, `config/detekt/detekt.yml` y `app/build.gradle.kts`. La integración continua ejecuta todo en `.github/workflows/quality.yml`.

La documentación funcional está en `.docs/`:

- `.docs/index.yaml`: índice y datos del proyecto.
- `.docs/architecture.yaml`: capas, paquetes y flujos.
- `.docs/screens.yaml`: actividades, fragmentos y navegación.
- `.docs/data.yaml`: modelos y persistencia.
- `.docs/smb.yaml`: conexión, listado, DataSource e índice de cues.
- `.docs/playback.yaml`: pipeline de reproducción.
- `.docs/build.yaml`: variantes, tamaño y dependencias.
- `.docs/quality.yaml`: herramientas, comandos y tests.

## Instalar por ADB

1. Habilita depuración ADB en el Chromecast/Android TV y conéctalo a la misma red.
2. Conecta ADB al dispositivo:

```powershell
adb connect <IP_DEL_DISPOSITIVO>:5555
adb devices
```

3. Instala la APK (reemplaza la existente si ya está instalada):

```powershell
adb -s <IP_DEL_DISPOSITIVO>:5555 install -r app/build/outputs/apk/debug/app-debug.apk
```

Para release firmado, usa la ruta del APK firmado en el mismo comando `adb install -r`.

## Uso

1. Introducir la IP o el nombre del servidor.
2. Introducir la contraseña, o dejarla vacía para acceso invitado.
3. Pulsar `Conectar`.
4. Si hay varios recursos compartidos, seleccionar el deseado.
5. Navegar con el mando.
6. Pulsar `Menú` o el botón de estrella para guardar la carpeta actual como favorita.
7. Seleccionar un archivo de vídeo para reproducirlo.

El acceso con sólo IP y contraseña funciona si el servidor acepta un nombre de usuario vacío o acceso invitado. Si el NAS exige un usuario, será necesario ampliar el formulario en una revisión posterior.

`Cambiar conexión` borra la sesión guardada y vuelve al login. Los favoritos se guardan por conexión.

## Sobre vídeo 4K mostrado a 720p

La interfaz está diseñada para 720p, pero Android normalmente decodifica el vídeo a su resolución original y después escala la imagen. Que un archivo 4K se pueda reproducir depende del decodificador hardware del Chromecast y del códec/perfil usado.

La app intenta reproducción directa. Si el dispositivo no admite el archivo, muestra un error. No realiza transcodificación ni decodificación software forzada.

Para probar compatibilidad real se recomienda usar archivos H.264/AVC, HEVC/H.265 y VP9 por separado.

## Estructura

```text
.docs/                        Documentación funcional en YAML
app/src/main/java/com/keyro/tvsamba/
├── data/
│   ├── ConnectionConfig.kt
│   ├── FavoriteStore.kt
│   ├── SessionStore.kt
│   └── WatchStore.kt
├── smb/
│   ├── MatroskaCueIndex.kt
│   ├── SeekableMatroskaExtractor.kt
│   ├── SmbConnection.kt
│   ├── SmbDataSource.kt
│   ├── SmbErrors.kt
│   └── SmbPaths.kt
└── ui/
    ├── BrowserFragment.kt
    ├── DirectoryAdapter.kt
    ├── EntryAdapter.kt
    ├── LoginFragment.kt
    ├── MainActivity.kt
    ├── PlayerActivity.kt
    ├── SharePickerFragment.kt
    └── ThumbnailLoader.kt
```

## Próximos pasos sugeridos

1. Probar login, navegación y favoritos contra el NAS real.
2. Medir el rendimiento de vídeo 1080p y 4K por SMB.
3. Ajustar el búfer de reproducción según la red.
4. Añadir reconexión automática si el NAS o la red se reinician.
5. Valorar un núcleo Rust para SMB sólo si las mediciones muestran un cuello de botella real.
