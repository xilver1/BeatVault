# BeatVault Android

Cliente Android nativo de BeatVault. Diseño: [`docs/android/technical-design.md`](../docs/android/technical-design.md).
Hitos y criterios de aceptación: [`docs/android/milestones.md`](../docs/android/milestones.md).

**Hoy funcionan** el inicio de sesión, la biblioteca, las playlists y las descargas de YouTube,
probados en el emulador contra el backend real. Faltan el reproductor y la exportación al USB. Para
usarla con el servidor de casa hay que desplegar antes el backend y montar la PKI:
[estado actual](../docs/android/milestones.md#estado-actual-2026-12-12).

## Módulos

| Módulo | Tipo | Contenido |
|--------|------|-----------|
| `:engine` | Kotlin/JVM | Hash de contenido (compatible con `bvault-hash`), `state.json`, fusión y planificador del export al USB |
| `:core` | Android library | Red (OkHttp + Retrofit), errores, sesión cifrada (Tink + Keystore + DataStore), autenticación, biblioteca y playlists con caché (Room), descargas de YouTube |
| `:app` | Android app | UI Compose + Material 3, tema `BvTheme`, navegación, Hilt |

## Requisitos

- JDK 17.
- Android SDK con la plataforma **37.1** (AGP la descarga sola si las licencias están aceptadas).
- `local.properties` con `sdk.dir=…` (no se versiona).

## Verificación (gate de cada hito)

```
./gradlew verify
```

Ejecuta todos los tests (JVM y Robolectric), el lint y genera `app/build/outputs/apk/debug/app-debug.apk`.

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
y descarga de YouTube de verdad desde la conexión de este PC.

## Notas

- `app/src/main/res/raw/beatvault_root_ca.pem` es una CA **provisional** (su clave privada se
  descartó al crearla). Se sustituye por la raíz real cuando exista la PKI (diseño §4.2).
- Los vectores de `engine/src/test/resources/hash_vectors.json` son una copia de
  `bvault-app/crates/bvault-hash/fixtures/hash_vectors.json`. Si cambian allí, hay que copiarlos.
- Robolectric 4.18 llega hasta la API 35; los tests Robolectric corren en 35 aunque la app
  apunte a la 36.
