# BeatVault Android

Cliente Android nativo de BeatVault. Diseño: [`docs/android/technical-design.md`](../docs/android/technical-design.md).
Hitos y criterios de aceptación: [`docs/android/milestones.md`](../docs/android/milestones.md).

**Hoy funcionan**, contra el clúster real por HTTPS: la biblioteca y las playlists, el reproductor, las
descargas de YouTube y Soulseek, importar playlists de Spotify, poner cues y ajustar el beatgrid, la
exportación al USB para los CDJ y el modo «Pinchar» (dos decks en el móvil, con o sin la DDJ-200).
Lo que falta probar en el móvil: [estado actual](../docs/android/milestones.md#estado-actual).

## Módulos

| Módulo | Tipo | Contenido |
|--------|------|-----------|
| `:engine` | Kotlin/JVM | Hash de contenido (compatible con `bvault-hash`), `state.json`, fusión y planificador del export al USB |
| `:core` | Android library | Red (OkHttp + Retrofit), errores, sesión cifrada (Tink + Keystore + DataStore), autenticación, biblioteca y playlists con caché (Room), descargas de YouTube y Soulseek, importaciones de Spotify, marcas (cues y beatgrid), exports y subidas |
| `:app` | Android app | UI Compose + Material 3, tema `BvTheme`, navegación, Hilt; reproductor, worker de export al USB y el modo Pinchar (`dj/`: motor de audio, MIDI de la DDJ-200, key lock y grabación) |

## Requisitos

- JDK 17.
- Android SDK con la plataforma **37.1** (AGP la descarga sola si las licencias están aceptadas).
- `local.properties` con `sdk.dir=…` (no se versiona).

## Verificación (gate de cada hito)

```
./gradlew verify
```

Ejecuta todos los tests (JVM y Robolectric), el lint y genera `app/build/outputs/apk/debug/app-debug.apk`.

## Instalarla en el móvil por USB

```
.\install_phone.ps1
```

Compila la app, la instala sobre la que haya (conserva la sesión y la biblioteca) y la abre. El móvil
necesita la *depuración USB* activada (Ajustes > Sistema > Opciones para desarrolladores). Con
`-Test` pasa antes los tests y el lint, y con `-SkipBuild` instala la última compilación.

## Verla funcionando en el emulador

`dev/local_stack.py` levanta en este PC el backend real (Postgres, gateway y analysis-worker) con
TLS y una biblioteca de prueba, así que no hace falta el servidor de casa ni la PKI. Necesita
Docker Desktop en marcha, `cargo`, `ffmpeg` y `openssl`.

```
python dev/local_stack.py
```

Cuando diga `Ready`, instala la app de debug en el emulador (Run en Android Studio o
`./gradlew installDebug`) y entra en `https://10.0.2.2:8443` con `demo` / `beatvault`. Hay que
compilarla **después** de la primera ejecución del script: es cuando se crea la CA local en la que
confían las compilaciones de debug (nunca las de release). `--reset` empieza de cero.

Con `--youtube` arranca además el servicio real de descargas y su sidecar, y la pestaña Añadir busca
y descarga de YouTube de verdad desde la conexión de este PC. Con `--soulseek` arranca Soulseek con una
red inventada; con `--soulseek real`, con la de verdad (necesita la cuenta en `dev/.local/soulseek.json`).

## Notas

- `app/src/main/res/raw/beatvault_root_ca.pem` es la raíz de los certificados del servidor (diseño
  §4.2). Es pública; su clave no está en el repositorio.
- Los vectores de `engine/src/test/resources/hash_vectors.json` son una copia de
  `bvault-app/crates/bvault-hash/fixtures/hash_vectors.json`. Si cambian allí, hay que copiarlos.
- Robolectric 4.18 llega hasta la API 35; los tests Robolectric corren en 35 aunque la app
  apunte a la 36.
