# BeatVault Android — Hitos de desarrollo

| | |
|---|---|
| **Actualizado** | 2026-12-28 |
| **Relación** | Desglosa las fases del [documento técnico §18](technical-design.md#18-plan-de-implementación-por-fases) en hitos pequeños, cada uno con criterios de aceptación comprobables |

## Estado actual

**La app funciona de principio a fin contra el clúster real, por HTTPS**, desde el emulador de
Android. En tu móvil ya funcionan tu cuenta de YouTube y el export a un USB que abre rekordbox; falta
probar allí lo demás, con tu biblioteca.

Recorrido en vídeo e interactivo: [BeatVault en uso](https://claude.ai/artifact/5afuWWJ1ziPrLPpAygdBzL)
(privado; se actualiza con cada hito).

| Qué | Estado |
|---|---|
| Iniciar sesión y ver la biblioteca y las playlists, también sin conexión | ✅ Contra el clúster |
| Crear, renombrar y borrar playlists; añadir y quitar pistas | ✅ Contra el clúster |
| Buscar, pegar o compartir un enlace de YouTube y descargarlo | ✅ Contra el clúster, con YouTube real |
| Reproducir música, con la pantalla apagada y desde los auriculares | ✅ Contra el clúster |
| Ver los dispositivos con la sesión abierta y cerrarlos | ✅ Contra el clúster |
| Exportar al USB: añadir, actualizar y quitar playlists | 🟡 El export desde tu Pixel funciona en rekordbox (2026-12-13). Falta comprobar allí actualizar una playlist, las ondas y el beatgrid, y desconectar el USB a mitad (M9) |
| Descargar una playlist entera de YouTube | ✅ Contra el clúster, con una playlist pública |
| Conectar tu cuenta de YouTube y ver tus playlists privadas | ✅ En tu móvil, con tu cuenta (2026-12-13) |
| Ondas y beatgrid como los de rekordbox | ✅ Desplegado; comparado con 129 canciones (técnico §19.31). Las ya importadas se rehacen al volver a importar su playlist (§19.21) |
| Ver desde cualquier pantalla, y en una notificación, cómo van las descargas y los exports | 🟡 Hecho (M22); falta en tu móvil |
| Poner cue points, ajustar el beatgrid y llevarlos al USB | 🟡 Hecho (M19, M20); falta en tu móvil y abrir un USB en rekordbox |
| Soulseek: describir lo que buscas, elegir entre los candidatos y descargar | 🟡 Contra el clúster, con la red real y la IA real (2026-12-13). Falta tu prueba con música que conoces (M15 y M16) |
| Subir canciones del móvil o de Google Drive | 🟡 Del móvil, probado en el emulador; de Drive, falta en tu móvil. Con la app abierta y hasta 200 MB por archivo; lo demás es M11 |
| Importar una playlist de Spotify: cada canción buscada en YouTube y Soulseek a la vez, y elegir de dónde | 🟡 Desplegado (M18); falta en tu móvil |
| Pinchar desde el móvil, con o sin la DDJ-200: sync, cues, bucles, efectos, plato, key lock, tonalidad y grabar | 🟡 Probado en tu Pixel con la mesa durante el desarrollo ([investigación](../dj/research.md)) |

Última verificación completa (2026-12-28): app, 455 tests de 455; backend, 177 de 181. Fallan un ejemplo
de documentación roto desde antes ([técnico §19.13](technical-design.md#19-hallazgos-colaterales-en-el-código-actual))
y tres tests que comparan horas, cuando el reloj del Postgres de Docker va unos segundos por detrás del PC.

**Falta para darla por terminada hasta aquí:** las comprobaciones manuales en tu móvil de M1, M2,
M4, M5 y M12, incluido iniciar sesión en YouTube. La PKI ya está montada (técnico §4.2) y la app lleva la raíz real.

## Reglas

- Un hito está **terminado** solo cuando pasan todos sus tests automáticos y se ha hecho su
  comprobación manual (si la tiene). Nada de "funciona en mi móvil".
- Los tests de un hito se quedan para siempre en la suite: los hitos posteriores no pueden
  romperlos.
- Comando de verificación de la app (desde `bvault-android/`):

  ```
  ./gradlew verify
  ```

  (`verify` agrupa los tests de `:engine`, `:core` y `:app` —JVM y Robolectric—, el lint de
  `:core` y `:app` y el APK de debug.)

  Comando de verificación del backend (desde `bvault-app/`): `cargo test --workspace`. Los tests
  que necesitan Postgres llevan `#[ignore]` y se ejecutan con `cargo test -- --ignored` y
  `DATABASE_URL` apuntando a un Postgres efímero (Docker).
- Tipos de test: **JVM** = test unitario en la JVM (rápido, sin emulador). **Robolectric** =
  APIs de Android simuladas en la JVM. **Instr.** = test instrumentado en un emulador o
  dispositivo. **Rust** = `cargo test`. **Manual** = lista de comprobación.
- **No hay un reproductor propio para probar** (decidido el 2026-12-12). Los exports se comprueban
  abriendo el USB en rekordbox 5 y 6, y en un reproductor prestado o de club cuando se pueda. Eso
  último no frena el desarrollo, pero se anota como pendiente: nada se da por comprobado en un CDJ sin
  haberlo visto. **Modelos de referencia: CDJ-2000 y XDJ-700** (técnico §16.1).

## Resumen

| Hito | Fase | Contenido | Depende de | Estado |
|------|------|-----------|------------|--------|
| M0 | 0 | Vectores de hash compartidos Rust ↔ Kotlin | — | ✅ Hecho |
| M1 | 1 | Esqueleto de la app que compila, con tests, lint y CA empaquetada | — | 🟡 Automático hecho; falta la prueba manual en dispositivo |
| M2 | 1 | Cliente de API, servidor configurable y login con token cifrado | M1 | 🟡 Hecho contra el clúster por HTTPS; falta en tu móvil |
| M3 | 0 | Backend: sesiones deslizantes, `/auth/me`, `/auth/sessions`, `/health` con versión | — | ⬜ |
| M4 | 1 | Biblioteca y playlists (lectura + CRUD) con caché Room | M2 | 🟡 Automático y emulador hechos; falta tu biblioteca real |
| M5 | 1 | Reproductor con forma de onda | M4 | 🟡 Hecho contra el clúster; falta en tu móvil |
| M6 | 2 | Motor de exportación (Kotlin puro): `state.json`, fusión y planificador | M0 | ✅ Hecho |
| M7 | 2 | Backend de exportación: contenido explícito, ids, hash de `Staging`, `inspect`, TTL | — | 🟡 Hecho y desplegado; falta abrir en rekordbox un USB con huecos en los ids |
| M8 | 2 | Escritor SAF + worker de exportación + reanudación | M6, M7 | 🟡 Hecho, y copia a un USB desde tu Pixel; falta desconectarlo a mitad y reanudar |
| M9 | 2 | Pantalla de exportación de extremo a extremo, comprobada en rekordbox | M8 | 🟡 El export inicial funciona en rekordbox; faltan otras comprobaciones a mano |
| **M22** | 3 | **Seguir lo que está en marcha y encontrar lo nuevo**: aviso global, notificación, descargas plegables | M9, M12a | 🟡 Automático y emulador hechos; falta en tu móvil |
| **M19** | 2 | **Cue points y beatgrid**: guardarlos y escribirlos en el USB | M9 | 🟡 Automático hecho; falta abrir un USB en rekordbox |
| **M20** | 2 | **Cue points y beatgrid**: editor en la app, onda ampliada y vista horizontal | M5, M19 | 🟡 Automático y emulador hechos; falta en tu móvil |
| M21 | 2 | Traer al servidor los cue points puestos en el CDJ | M19 | ⬜ |
| **M23** | 3 | **Calidad real del sonido**: a qué suena cada canción | M4 | 🟡 Desplegado; falta en tu móvil |
| **M24** | 2 | **Editar cualquier USB**, también uno de rekordbox | M9 | 🟡 Probado con tu USB real desde el PC; falta en tu móvil y abrirlo en rekordbox |
| M10 | 3 | Tiempo real (WebSocket) | M3 | ⬜ |
| M11 | 3 | Subida reanudable de hasta 2 GB | M10 | 🟡 Solo una primera versión: con la app abierta y hasta 200 MB |
| **M12a** | 3 | **YouTube**: buscar, pegar o compartir un enlace y descargar | M4 | 🟡 Automático y emulador hechos, con YouTube real y contra el clúster; falta en tu móvil |
| **M12b** | 3 | **YouTube**: playlists y cookies (retira Connect) | M12a | ✅ Hecho, también en tu móvil con tu cuenta |
| M13 | 4 | Distribución: release firmado, actualizador | M1 | ⬜ |
| M14 | 5 | Pistas buscadas: base común para importar listas | M12a | ⬜ Soulseek ya no lo necesita |
| **M15** | 5 | **Soulseek**: conexión, descarga y verificación | M12a | 🟡 Desplegado y comprobado en la red real; falta en tu móvil |
| **M16** | 5 | **Soulseek**: búsqueda con IA | M15 | 🟡 Funciona en la red real; falta medir el acierto con tus búsquedas |
| **M17** | 5 | **Spotify**: investigación | — | ✅ Medido: el audio viene de YouTube, comprobado con el fragmento de Spotify |
| **M18** | 5 | **Spotify**: importar playlists | M17 | 🟡 Pantalla de importación con YouTube y Soulseek a la vez; falta sincronizar y probarlo en tu móvil |
| **M25** | 5 | **SoundCloud**: con tu cuenta, tus me gusta, tus playlists y su buscador, en la mejor calidad | M12a | 🟨 Desplegado (2026-12-29, gateway y yt-dlp-ingest `a76f993`); falta probarlo en tu móvil con tu cuenta |

**Orden**: M15, M16 y M22 se adelantaron el 2026-12-13, a petición tuya. Después van M19 y M20, y se intercala el
resto. YouTube se adelanta porque ya no depende del tiempo real (M10). El orden dentro de la fase
5 es el de importancia: Soulseek antes que Spotify, que además necesita de dónde sacar el audio.

**Siguiente:** probar en tu móvil M19, M20, M22 y Soulseek, y abrir en rekordbox un USB con cue points puestos en la app.

Aparte, en investigación:

- [Pinchar con el móvil y una controladora](../dj/research.md). Necesita M19 y M20.
- [Bandcamp, Beatport, TIDAL y Spotify](other-sources-research.md). Compras en los dos primeros, listas en los otros dos.

---

## M0 — Vectores de hash compartidos

La identidad de una pista (`bvault-hash`: xxh3-64 sobre el primer MiB + la longitud en u64 LE)
debe calcularse igual en el móvil.

- **Rust**: un test en `bvault-hash` genera ficheros de prueba deterministas (tamaños 0, 1,
  1 MiB − 1, 1 MiB, 1 MiB + 1 y 3 MiB + 17, con contenido de un PRNG con semilla fija) y
  compara con `fixtures/hash_vectors.json`. Con `BVAULT_REGEN_VECTORS=1` lo regenera.
- **JVM**: `ContentHashTest` regenera los mismos contenidos en Kotlin y comprueba los hashes
  del mismo `hash_vectors.json` (copiado en los recursos de test de `:engine`). Incluye también
  el xxh3 del fichero completo, que usarán las entradas `Staging` del manifest.
- **JVM**: hash streaming = hash de un buffer completo, para todos los tamaños.

**Hecho cuando:** los dos lados pasan con el mismo fichero de vectores.

## M1 — Esqueleto de la app

- Proyecto `bvault-android/` con módulos `:app`, `:core` y `:engine`; catálogo de versiones
  `gradle/libs.versions.toml`; Hilt; Compose + Material 3; capa de tema `BvTheme`.
- `network_security_config.xml`: sin tráfico en claro; confianza = CA del sistema + raíz
  BeatVault (`res/raw/beatvault_root_ca.pem`, provisional hasta que exista la PKI).
- **JVM**: `ServerUrlTest` (normalización y validación de la URL del servidor: esquema https
  obligatorio, sin barra final, sin path ni query).
- **Robolectric**: la app arranca y pinta la pantalla de bienvenida.
- **Lint**: sin errores (los avisos se revisan, no bloquean).

**Hecho cuando:** `./gradlew testDebugUnitTest lintDebug assembleDebug` pasa y el APK de debug
se instala y abre en un dispositivo (manual).

## M2 — Cliente de API y login

- `ApiClient` (OkHttp + Retrofit + kotlinx.serialization) con el modelo de errores
  `{"error": …}` → `AppError`.
- `AuthInterceptor`: añade `Authorization`; ante un 401 borra la sesión y emite el evento
  "sesión caducada".
- `TokenStore` cifrado (Tink AEAD; en producción la clave va envuelta en el Android Keystore).
- Pantallas: servidor (con prueba de conexión a `/health`) y login.
- **JVM (MockWebServer)**: login OK guarda el token; 401 → `AppError.Unauthorized`; 500 con
  cuerpo `{"error"}` → `AppError.Server(msg)`; sin red → `AppError.Network`; la cabecera
  `Authorization` se envía; un 401 en otra llamada borra la sesión.
- **JVM**: `TokenStore` cifra (el valor persistido no contiene el token en claro), descifra,
  y un ciphertext manipulado → sesión inválida, no crash.
- **JVM**: deserialización de cada modelo con ejemplos sacados de `openapi.yaml`.
- **Manual**: login contra el servidor real (por LAN; por Tailscale cuando exista TLS).

## M3 — Sesiones

- ✅ La sesión se alarga sola mientras se usa la app, hasta un año después de iniciarla
  (`bvault-meta::lookup_session`, compartida por el gateway y el export-builder; migración `0013`).
- ✅ `GET /auth/me`, `GET/DELETE /auth/sessions`, `device_name` al iniciar sesión y `/health` en JSON
  con `api_version`.
- ✅ App: pantalla "Dispositivos", con cierre de sesión a distancia.
- ✅ **Rust (Postgres)**: con más de la mitad del tiempo no se alarga, con menos sí, caducada no
  revive y ninguna pasa del año; un móvil perdido se puede echar, pero no el de otro usuario.
- ✅ **Robolectric**: con la sesión cerrada desde otro sitio, la app vuelve al inicio de sesión aunque
  el servidor conteste antes de que haya pantalla (un fallo de M2 que salió al grabar el vídeo).
- ✅ `cpcu` corregido en el Deployment del gateway (2026-12-12).

## M4 — Biblioteca y playlists

- Backend (migración `0011`): `analysis_status` y `format` en las pistas, `GET /playlists/{id}/tracks`
  en el orden en que se añadieron, `PATCH /playlists/{id}`, `track_count` en las playlists y
  paginación estable (antes, las pistas importadas a la vez podían repetirse o perderse entre
  páginas).
- App: repositorios con caché Room (*stale-while-revalidate*), pantallas de biblioteca
  (búsqueda, orden, filtro "sin analizar", selección múltiple) y de playlists (crear, renombrar,
  añadir/quitar, borrar).
- **Decisión — la caché guarda la biblioteca entera**, que se descarga en páginas de 500, en
  lugar de solo la página visible. Es lo que permite buscar sin conexión, ignorar los acentos y
  ordenar por BPM (el servidor no puede: el BPM no está en su base de datos).
- **JVM/Robolectric**: repositorio — un error de red mantiene la caché y emite el error; un
  refresco cortado a mitad no borra nada; borrar una playlist la quita de la caché solo si el
  servidor la borró; la respuesta de una sesión ya cerrada se descarta; cerrar sesión vacía la
  caché.
- **Robolectric**: DAO de Room (buscar, ordenar, filtrar, purgar miles de pistas) y pantallas.
- **Rust (Postgres)**: `analysis_status` en todas las combinaciones de almacén y cola; un trabajo
  se reintenta hasta agotar los intentos; `PATCH` con nombre duplicado → 409; nadie ve ni
  cambia las playlists de otro.
- **Emulador, contra el backend real** (`dev/local_stack.py`): hecho el 2026-12-12, incluido sin
  conexión, letra al 200 % y cierre de sesión.
- **Manual (pendiente)**: navegar tu biblioteca real de cientos de pistas. Requiere
  la PKI (§4.2 del técnico).

## M5 — Reproductor

- ✅ Backend: rangos (206/416), `Content-Type` real y `ETag` en `/tracks/{hash}/raw`;
  `GET /tracks/{hash}/waveform`, con 400 columnas.
- ✅ App: `PlaybackService` (Media3), mini-reproductor en todas las pantallas, reproductor completo y
  caché de 1 GB con lo ya escuchado.
- **Decisión — un toque reproduce y mantener pulsado selecciona** (antes, un toque seleccionaba).
- **Decisión — la forma de onda entra ya** (era P2): es la forma más rápida de encontrar el drop.
- La cola guarda solo el hash de cada pista; la dirección del servidor se resuelve al leer.
- ✅ **Rust**: fichero entero, rangos, 416 y 404 para quien no tiene la pista.
- ✅ **JVM/Robolectric**: cada lectura lleva el token y pide solo lo que falta; lo ya escuchado suena
  con el servidor apagado; al arrastrar se ve el tiempo y se salta al soltar, también con TalkBack.
- ✅ **Emulador contra el clúster** (2026-12-12): saltar al 70 %, pantalla apagada, botón de los
  auriculares, notificación, sin conexión y recuperación.
- **Pendiente**: guardar pistas y playlists enteras en el móvil (técnico §9.3). Android no reproduce
  AIFF: la app lo avisa.
- **Manual (pendiente)**: en tu móvil, con Bluetooth y fuera de casa.

## M6 — Motor de exportación (lógica pura)

Todo en `:engine`, sin Android, testeado en la JVM.

- `UsbState` (`state.json`): serialización ida y vuelta; versión de formato desconocida →
  error explícito.
- `UsbMerger` (§10.3.1): entrada = estado del USB + acciones por playlist + playlists añadidas
  + hashes actuales del servidor; salida = cuerpo de `POST /exports` + diferencias por playlist.
- `ExportPlanner` (§10.5): entrada = manifest + listado del USB (+ estado); salida = plan
  (añadir, reescribir, saltar, huérfanos, espacio).
- **JVM — fusión:** añadir B con A en el USB → A se conserva; actualizar A → coge los hashes del
  servidor; mantener A modificada en el servidor → instantánea; quitar A; ids existentes
  conservados y nuevas pistas en `max+1` (en orden de hash); nombres duplicados → sufijo
  " (2)"; diferencias "+N −M" correctas; USB de otro usuario → error de propietario.
- **JVM — plan:** USB vacío → todo ADD; USB al día → todo SKIP; audio del mismo tamaño → SKIP
  (sin leerlo); `Staging` del mismo tamaño y distinto hash → REWRITE (**regresión del bug de
  la CLI, §19.1**); `Staging` con el hash registrado en `state.json` → SKIP sin leer;
  huérfanos = solo `Contents/` y `USBANLZ/` fuera del manifest; espacio insuficiente →
  bloqueante; `.bvault-tmp` sobrantes → a borrar.

**Hecho cuando:** todos los casos anteriores pasan.

## M7 — Backend de exportación

- ✅ `POST /exports` acepta el contenido exacto del USB (`playlists` + `track_ids`) y devuelve los ids
  finales y `skipped`, con el motivo. Con `playlist_ids` sigue funcionando para la CLI.
- ✅ Ids estables: una pista conserva el suyo y las nuevas van detrás de todos los conocidos.
- ✅ Cada fichero generado lleva su resumen xxh3, para no reescribir los que ya están.
- ✅ `POST /exports/inspect` lee el `export.pdb` de un USB sin registro, también los de rekordbox.
- ✅ Una exportación caduca tras 24 h **sin uso**, no 24 h después de crearse.
- ✅ El manifiesto va en el orden seguro de escritura, con `export.pdb` al final.
- ✅ La memoria ya no crece con la biblioteca: 500 pistas pasan de 206 MiB a 5 MiB. Con el límite de
  100 MiB del pod, el código anterior se habría caído a partir de unas 250 (técnico §19.26).
- ✅ CLI: reescribe los ficheros que cambian aunque midan lo mismo, los verifica al llegar, no toca
  `export.pdb` si ha fallado otro y conserva la exportación para reintentar.
- **Decisión** — dos playlists con el mismo nombre, o sin nombre, se rechazan (400): en el reproductor no
  se distinguirían. La app ya añade " (2)".
- ✅ **Rust**: ids con huecos → `validate_pdb` sin avisos; añadir una playlist no cambia ningún ANLZ de
  las pistas anteriores; los resúmenes y tamaños coinciden con los ficheros; lo que se lee de un PDB es
  lo que se escribió; un PDB dañado en cualquier byte no tumba el servidor.
- ✅ **Rust (Postgres)**: `not_in_library` y `not_analyzed`; nadie ve pistas ni exportaciones de otro; las
  peticiones sin sentido no dejan restos.
- ✅ **CLI contra un servidor de prueba**: los fallos del técnico §19.1 y §19.2 (el test del PDB del mismo
  tamaño falla sin el arreglo).
- ✅ **Contra el clúster** (2026-12-12): contenido explícito, ids con huecos, añadir playlists sin tocar los
  ANLZ anteriores, pistas ajenas en `skipped`, e `inspect` devuelve las mismas playlists en el mismo
  orden.
- **Pendiente**: abrir en rekordbox un USB con huecos en los ids.

## M8 — Escritor SAF y worker

- ✅ `SafUsbFileSystem` (listar, crear, escribir con tmp + sync + rename, borrar), `ExportWorker`
  en primer plano, orden de escritura (§10.6) y reanudación (§10.7).
- ✅ Las bibliotecas grandes ya no dependen del minuto que espera el ingress: el servidor prepara la
  exportación en segundo plano y la app pregunta (técnico §19.29).
- ✅ Se borran los `PIONEER/DeviceLibBackup/*.json` de exportaciones anteriores, solo los que escribió
  BeatVault.
- ✅ Antes de reescribir un ANLZ se compara con el hash que guardó `state.json`. Si ha cambiado fuera de
  BeatVault (un cue puesto en el CDJ), el plan lo avisa y no se pisa sin confirmar (técnico §11.1).
- ✅ **JVM**: un hash de audio incorrecto se reintenta 3 veces y después se marca como error; cortar el USB
  en cualquier escritura y reanudar deja el mismo contenido, y nunca hay un `export.pdb` nuevo sin todo
  su audio.
- ✅ **Robolectric** (en vez de instrumentado): `SafUsbFileSystem` con un `DocumentsProvider` falso, con y
  sin rename, sin espacio y con fallos de E/S.
- ✅ **Emulador** (2026-12-13), con el backend local y un disco extraíble FAT de 512 MB: exportar una
  playlist; añadir otra copiando solo lo que falta; expulsar el disco a mitad y volver a ponerlo: la
  copia sigue sola. Las 7 pistas son idénticas a las originales byte a byte, y el `export.pdb` tiene las
  dos playlists en su orden.
- **Sin probar**: la raíz de un USB. El disco del emulador cuenta como tarjeta SD, y Android no deja elegir
  su raíz, así que se usó una carpeta con una versión temporal de la app. Para un USB, el código de
  Android sí lo permite. Tampoco se ha tirado del cable sin expulsar, salvo en los tests.
- ✅ **Servidor en el clúster** (2026-12-13): contesta en 0,04 s y tiene listas 14 pistas en 3,2 s, con el
  avance; salen los mismos ficheros que sin `background`, y las comprobaciones de M7 siguen pasando.
- ✅ **Un USB desde tu Pixel** (2026-12-13). **Pendiente**: desconectarlo a mitad de la copia y reanudar.

**Cómo quedó** (decidido el 2026-12-12):

- *Bibliotecas grandes*: `POST /exports` con `background: true` contesta enseguida con el `export_id`, y
  `GET /exports/{id}` dice `building` (con hechas y total), `ready` (con la respuesta de hoy) o `failed`. Si el
  pod se reinicia, da 404 y la app lo vuelve a pedir. Sin `background`, todo sigue igual para la CLI.
- *Reparto*: interfaz `UsbFileSystem` y transferencia en `:engine`; SAF, trabajo en curso y API en `:core`;
  `ExportWorker` y pantalla en `:app`.
- *Cambios hechos fuera de BeatVault*: la fecha no basta, porque puede que el reproductor no la ponga bien.
  `state.json` guardará la fecha de cada fichero tal como quedó al escribirlo; si no es la misma, se lee
  el fichero. Un ANLZ cambiado se conserva salvo que se confirme.
- *Proveedores sin rename*: el `.bvault-tmp` se borra después de escribir el fichero final, así que si
  aparece al reanudar, ese fichero está a medias.
- *Ficheros pequeños*: se descargan 4 por delante (son 3 por pista); el audio, en directo al USB.
- *USB desconectado*: espera 10 minutos a que vuelva y sigue solo; después queda en pausa con "Continuar".
- *Pantalla mínima* adelantada de M9 para poder probarlo en un móvil: elegir USB y playlists, ver el plan,
  copiar y resultado. Un USB con contenido de rekordbox o de otro usuario se rechaza.

## M9 — Exportación de extremo a extremo

- ✅ Backend: `POST /tracks/lookup`, para poner título a las pistas que figuran en `state.json`.
  Desplegado y comprobado en el clúster (2026-12-13).
- ✅ Pantallas: "En este USB", con cada playlist comparada con la de la cuenta y el espacio libre; actualizar
  o quitar cada una, y "Actualizar todas"; plan, transferencia con el tiempo que queda, y resultado.
- ✅ Al actualizar, la playlist toma también su nombre nuevo.
- ✅ Borrar lo que ya no usa ninguna playlist, solo si se marca. Solo toca archivos con los nombres que pone
  BeatVault: en `Contents/` puede haber música de otros programas.
- ✅ **Robolectric**: la pantalla recorre los estados (leyendo USB → plan → transfiriendo → listo / error),
  también con el USB desconectado a mitad de la limpieza.
- ✅ El plan avisa de las pistas en un formato que los modelos de referencia no leen (FLAC), de las que no
  están analizadas y de las que tienen cambios hechos en un reproductor, por su título.
- ✅ **Corregido**: si se tiraba del USB mientras se medía el espacio libre, quedaba un temporal en la raíz.
- ✅ **Emulador** (2026-12-13), con el backend local y un disco FAT: copiar dos playlists; cambiar una en la
  cuenta (dos pistas nuevas, una menos y otro nombre), poner un cambio en un ANLZ y quitar la otra con
  limpieza. Solo se copian las dos nuevas, el cambio se conserva, un archivo ajeno sigue ahí y el
  `export.pdb` coincide con `state.json`, con huecos en los ids.
- Un USB no puede quedarse sin ninguna playlist; para vaciarlo hay que formatearlo.
- ✅ **Export inicial, a mano** (2026-12-13): desde tu Pixel, y funciona en rekordbox. Fue una comprobación
  ligera.
- **Manual, pendiente (bloqueante en rekordbox; en un CDJ cuando se pueda):** añadir una playlist (la anterior
  sigue); actualizar una playlist con +/− pistas; quitar pistas (huecos en los ids); la carpeta
  `BVAULT/` no molesta; formas de onda y beat grid correctos. Cortar el USB a mitad y reanudar.
  Solo en un CDJ: poner un cue, guardarlo y volver a exportar; el plan debe avisar.

## M19 — Cue points y beatgrid: guardarlos y exportarlos

Diseño en técnico §11.1. Hecho el 2026-12-14, con una exportación tuya de rekordbox como referencia: 14 canciones,
cuatro de ellas con los ocho hot cues.

- La escritura de cue points de `bvault-core/src/anlz.rs`, rehecha: el `.DAT` lleva A–C y el `.EXT`, D–H y los
  ocho con color y nombre.
- Tabla `track_marks` por usuario y pista; `GET/PUT /tracks/{hash}/marks`. El export aplica las marcas sobre el
  análisis, y el BPM corregido llega a la biblioteca, a `export.pdb` y a `exportLibrary.db`.
- El cero de tiempo: el servidor dice cuánto se adelanta el reproductor en cada canción (técnico §19.24).
- ✅ **Contra los ficheros de rekordbox**: los cues de tres canciones salen **idénticos byte a byte**. En la cuarta, un
  MP3 de tasa variable, solo cambian los campos optativos con la posición dentro del MP3. Las rejillas
  llevan la misma numeración y difieren 1 ms como mucho, 5 ms en una.
- ✅ **Rust**: sin marcas, las listas de cues salen vacías como antes; con el compás movido, la rejilla también cubre lo
  que hay antes.
- ✅ **Rust (Postgres)**: las marcas de un usuario no las ve otro con la misma canción; un cambio sobre una
  versión antigua se rechaza.
- **Fuera**: memory cues y loops. La muestra no tiene ninguno, y sin ella no hay con qué comparar. El código para
  escribir memory cues existe, sin comprobar. Tampoco traía colores elegidos ni nombres: se escriben según
  la descripción pública del formato, y hay que verlos en rekordbox.
- **Manual (en rekordbox; en un CDJ cuando se pueda)**: cada cue en su sitio, con su color y su nombre, y el
  beatgrid clavado al final de una canción larga.

## M20 — Cue points y beatgrid: editor en la app

Hecho el 2026-12-14. Pediste además que la onda fuese como la de rekordbox, una vista horizontal y poder
alternar entre la canción entera y la onda que se desplaza.

- **Ondas como las de rekordbox**: graves en azul, medios en cian y agudos en blanco, sin huecos ni
  contraste añadido. Antes se promediaban en 400 columnas, se elevaban a 1,6 y usaban los colores de la app.
- **Entera / Ampliada**: la ampliada corre bajo una aguja fija, con la rejilla (el 1 en rojo), los cues y el
  compás numerado como en rekordbox. Se arrastra, y se acerca con dos dedos o con botones.
- **Horizontal**: con la misma onda más ancha y todo lo demás alrededor. Un botón gira la pantalla aunque el móvil la
  tenga bloqueada, hasta salir del reproductor.
- **En vertical**, rehecha tras probarla tú: la canción entera va en cuatro líneas y la ampliada, de borde a borde.
- **Se oye al arrastrar**: en la ampliada, lo que pasa bajo la aguja, hacia delante y hacia atrás y a la velocidad del
  dedo, como un vinilo. En la canción entera el dedo recorre minutos, así que la música sigue desde donde lo dejas.
- **Ir adelante y atrás** de pulso en pulso o de compás en compás.
- **Cue points**: ocho hot cues A–H. Tocar uno vacío lo pone, tocar uno puesto salta a él, y mantenerlo pulsado
  permite moverlo, borrarlo, darle nombre y uno de los 16 colores de rekordbox. Se ajustan al pulso, salvo que se desactive.
- **Beatgrid**: «Aquí va el 1», ±1 y ±10 ms, BPM a mano o marcando el ritmo, ×2, ÷2 y volver al del análisis.
  «Aquí también va un 1», más adelante, saca el tempo exacto entre los dos 1, con cuatro decimales: lo pediste porque
  fuera del techno el análisis falla más.
- Se guarda solo y se puede deshacer. Sin conexión queda en el móvil y se envía al volver. Si otro móvil cambió algo
  entretanto, se conserva lo de ambos, cue a cue. Exportar envía primero lo pendiente.
- ✅ **Comparado con tu captura de rekordbox**, en el mismo segundo de la misma canción: mismo compás y misma
  forma. La mezcla de colores se ajustó con esa canción y otra: queda cerca, no idéntica.
- ✅ **MP3 de tasa variable**: los saltos caían hasta 1,2 s fuera de donde decía el reproductor. Ahora, 0 ms, medido con
  un fichero de prueba. A cambio, el primer salto hacia delante lee lo que hay en medio.
- ✅ **El sonido al arrastrar sale del mismo punto que el del reproductor**, medido en el emulador con dos MP3 de tasa
  constante: una muestra de diferencia como mucho. En uno de ellos, los saltos del reproductor se iban unos 5 ms a los 40 s; corregido.
- ✅ **JVM y Robolectric**: ajuste al pulso, numeración de compases, deshacer, cola sin conexión, conflictos; poner,
  saltar y cambiar sin arrastrar; que en horizontal quepa todo.
- ✅ **Emulador**, con el backend local: poner cues, mover la rejilla, deshacer, girar y letra al doble. El emulador
  no pasa de unos 50 fotogramas por segundo.
- ✅ **Al pausar, la música se queda donde está la línea**. Antes la línea se movía un poco después, y lo que se
  marcaba en pausa podía caer unos 100 ms al lado de lo que se veía.
- 🟡 **Saltar a un cue o soltar la onda**: se notaba un pequeño silencio. Android esperaba a tener medio segundo de
  sonido antes de empezar, y con la vista ampliada abierta usaba la salida que ahorra batería. Ya no hace ninguna de las
  dos cosas: en el emulador, de unos 240 a unos 190 ms. Falta oírlo en tu móvil.
- ✅ **La onda avanza pareja**: viste en tu móvil pequeños saltos cada pocos segundos. Eran las correcciones de posición
  del reproductor, que ahora se reparten. Medido en el emulador durante un minuto: él corrige hasta 200 ms de golpe y
  la onda no se aparta más de 1,5 ms por fotograma.
- **Límites**: en las partes muy flojas la onda va a saltos de altura, porque el análisis guarda 32 niveles. Las
  400 columnas antiguas se siguen sirviendo para las APK ya instaladas.
- **Fuera de esta versión**: memory cues y loops (M19), metrónomo, rejillas de tempo variable, y que el plan de
  exportación diga qué pistas cambian por sus marcas.
- **Manual**: en tu móvil, que la aguja coincida con lo que se oye, también por Bluetooth, y preparar un set
  y abrirlo en rekordbox.

## M21 — Traer los cue points del CDJ

- Leer del USB los ANLZ cambiados por el reproductor y ofrecer guardarlos en BeatVault.
- **Rust**: leer lo que escribe M19 devuelve lo mismo (ida y vuelta).
- **Manual**: cue puesto en el CDJ → aparece en la app → sigue ahí tras volver a exportar.

## M22 — Seguir lo que está en marcha y encontrar lo nuevo

Pedido el 2026-12-13, después de usar la app con muchas descargas.

- **Aviso global**, en la esquina inferior derecha de todas las pantallas menos el reproductor completo:
  una pastilla para descargas y subidas («3/12») y otra para el export («45 %»). Tocarla lleva a su
  pantalla, que no la repite. Al acabar, la de descargas dice durante 10 s cuántas hay nuevas, y tocarla las
  abre en la biblioteca; si alguna falla, lo dice y lleva a Descargas.
- **Notificación** con la cuenta, también con la app cerrada, y otra al acabar con las que han llegado y
  las que no. La del export dice ahora el porcentaje y el tiempo que queda. Cada una abre su pantalla.
- El servidor no dice qué parte de una canción lleva descargada, así que el progreso es de canciones
  terminadas sobre el total de la tanda. Dentro de cada una solo se sabe la etapa.
- Si en 10 min no cambia nada (una cola de Soulseek puede tardar horas), la notificación se retira y la app
  mira cada 15 min o más, cuando Android lo permite, para avisar al final.
- **Descargas**: cada grupo se pliega y dice cuántas tiene; su título se queda arriba al bajar. Por fuente
  empiezan plegados, así que se ven todas las fuentes a la vez. Tocar una descargada la muestra en la
  biblioteca.
- **Biblioteca**: filtro «Últimos 7 días», y separadores por día («Hoy», «Ayer») en el orden «Más recientes»,
  que ya era el de siempre. Lo que llega aparece sin tener que refrescar.
- ✅ **JVM y Robolectric**: cuenta de la tanda, también con la app cerrada y con más de 100 canciones; subidas
  sumadas; parar ante lo que no avanza; aviso según la pantalla; grupos plegados; salto a la pista.
- ✅ **Emulador** (2026-12-13), con el backend local: tanda de seis descargas simuladas en la base de datos, con la app
  delante y detrás; las dos notificaciones y sus saltos; export real de 15 pistas a un disco virtual. No se ha
  visto todavía que la notificación salga al momento: se pidió a Android al final, porque tardaba 10 s.
- **Manual**: en tu móvil, una descarga de varias canciones y un export, cada uno con la app cerrada.

## M23 — Calidad real del sonido

Pedido el 2026-12-15: comprobar, como hace Spek, que cada canción tiene la calidad que dice su bitrate.
Diseño en `technical-design.md` §11.2.

Rehecho el mismo día a petición del usuario: sin adjetivos (buena, mala, inflada) y sin mirar de dónde viene
el archivo. Se dice a qué suena, en la escala que ya conoce: 128, 320, FLAC.

- **Análisis**: hasta dónde llegan los agudos y a qué bitrate suena eso; además, alta resolución falsa, bits
  rellenados, estéreo falso y recortes del master. Revisión 4 del análisis: los temas ya analizados lo ganan
  cuando se vuelven a importar.
- **Servidor**: el objeto `quality` entero en cada pista.
- **App**: «Suena a 320» o «FLAC, pero suena a 128 · ⚠ no llega a 320» en la fila, y una tarjeta con el
  detalle al tocarla.
- ✅ **Rust**: cortes sintéticos (128, 192 y 320 de LAME, FLAC hechos de MP3, el suelo que deja el códec, temas
  que se apagan solos, cortos, silenciosos y oscuros, un escalón de diferencia), 96 kHz hecho de un CD, bits
  rellenados, estéreo falso, recortes, y la lista de pistas con y sin el dato.
- ✅ **Calibrado** con canciones reales del PC y falsificaciones hechas con ffmpeg: ver §11.2.
- ✅ **Robolectric**: la frase de cada caso, el aviso solo por debajo de 320, la tarjeta al tocarla; el dato
  llega de la API a la caché, y uno con una forma desconocida no rompe la sincronización.
- ✅ **Emulador** (2026-12-16), con el backend local: seis archivos subidos y analizados por el worker. Un FLAC
  y un 320 auténticos dicen «Suena a FLAC» y «Suena a 320»; un 320 y un FLAC hechos de un 128, «…, pero suena a
  128 · ⚠ no llega a 320», en rojo; en la tarjeta, un 96 kHz hecho de un CD dice «96 kHz, pero no tiene nada
  más de lo que cabe en 44,1», y un WAV de 24 bits rellenado, «24, pero usa 16».
- **Opus convertido** (2026-12-16, a raíz de una descarga de YouTube que decía «Suena a 320»): «Suena peor que
  320», revisión 5. ✅ Rust con un corte sintético y calibrado (§11.2); ✅ Robolectric, la frase y la tarjeta.
- **Manual**: en el móvil, una descarga de Soulseek que se sepa falsa, y ver la frase al analizarse.
- **Solo lo medido** (2026-12-29, a petición del usuario, tras ver «AAC 160, pero suena a 128» en SoundCloud):
  la app ya no dice «suena a» ni «no llega a 320», que eran deducciones. Dice qué es el archivo y hasta dónde
  llegan sus agudos: «AAC 160 · agudos hasta 16,5 kHz, como un MP3 128», «MP3 320 · agudos hasta 20,5 kHz»,
  «WAV · agudos completos», «MP3 320 · pasó por Opus». «Como un MP3 N» compara solo el corte con la tabla de
  LAME, y no se pone cuando el archivo ya es ese MP3. ⚠ y rojo cuando los agudos acaban antes que los de un 320
  de LAME (19,9 kHz) o pasó por Opus. Cambio solo de la app: el corte ya estaba medido y guardado en cada tema,
  así que no hace falta volver a analizar nada. Medido ese día: la calidad cuesta 0,05–0,25 s de un análisis
  de ~1 s por tema de 6 min en el PC; en el servidor, un tema de 5,8 min tardó 0,8 s entero.

## M26 — Compartir y guardar los archivos

Pedido el 2026-12-31: sacar del móvil el archivo de cualquier canción, o de una playlist entera o parte, para
mandarlo por WhatsApp o tenerlo en local. Analizado o no, tal cual se subió y con su título como nombre. No
tiene nada que ver con la exportación a USB para pinchar, que no cambia.

- **Dónde**: pulsación larga en canciones de la biblioteca o de una playlist → botón de compartir arriba a la
  derecha. En una playlist, el mismo botón sin seleccionar nada la exporta entera.
- **Compartir…**: la app baja los archivos a su caché y abre el menú de Android (WhatsApp, correo, Drive…).
  Solo se guardan los últimos compartidos; si no caben en el móvil, lo dice.
- **Guardar en el móvil**: el selector de carpetas de Android, cada vez (no se guarda un permiso para siempre,
  para no mezclarse con la carpeta del USB). Se copia en segundo plano, con notificación y la píldora de abajo
  a la derecha; una playlist va en una carpeta con su nombre. Lo que ya está con el mismo tamaño no se repite,
  y otro archivo con el mismo nombre nunca se sobrescribe: el nuevo se llama «… (2)».
- **Nombre**: el título de la biblioteca (en lo subido desde archivos, su nombre original) y su extensión.
- **Servidor**: nada nuevo; usa `GET /tracks/{hash}/raw`.
- ✅ **Pruebas**: core (nombres, copia, ya estaba, no sobrescribe, sin red, pista borrada, carpeta perdida,
  seguir tras cerrar la app, compartir y falta de espacio) y app (las dos pantallas, el botón, la píldora).
  Todo junto, 492 pruebas el 2026-12-31.
- **Manual**: en tu móvil, compartir por WhatsApp y guardar en una carpeta.

## M24 — Editar cualquier USB

Pedido el 2026-12-16: un USB exportado con rekordbox decía «La música de este USB no la puso BeatVault» y no
dejaba hacer nada. Ahora se conserva lo que hay y se puede editar cualquier playlist. Diseño en
`technical-design.md` §10.3.2.

- **Servidor**: `read_kept` lee las filas enteras del `export.pdb`; `POST /exports` acepta `keep` y
  `stick_pdb`, y las playlists nombran esas pistas `kept:<id>`; `/exports/inspect` da también análisis,
  portada y artista.
- **App**: un USB de rekordbox se adopta; `state.json` pasa al formato 2 con `kept`; la limpieza nunca borra
  sus ficheros; "Editar" en cada playlist del USB (quitar, subir, bajar, añadir) y "Nueva playlist en el USB".
- ✅ **Rust**: un USB "de otro programa" con artista, álbum, género, sello, tono y portada, reescrito junto a
  una pista nuestra: mismas filas salvo los ids de enlace, mismos enlaces, playlists en el orden pedido. Un
  export que mezcla una pista nuestra en una playlist de rekordbox, sin copiar nada suyo; y los rechazos.
- ✅ **Con el USB real del usuario, en una copia** (solo lectura): sus 14 pistas y 2 playlists salen iguales
  (mismos ids, rutas, títulos, análisis, enlaces y cadenas).
- ✅ **En el USB real, con su permiso** (2026-12-16, copia de seguridad antes): el código de la app desde el PC
  y el servidor local. Se editó su playlist grande (dos cambiadas de orden, una quitada, una nuestra) y se creó
  una mezclada. Su audio, sus análisis y sus portadas quedaron idénticos byte a byte; sus 14 filas, iguales; el
  validador, sin errores. Encontró un fallo: se sustituía `djprofile.nxs` (nombre del DJ y ajustes), que ahora
  se conserva. Después el USB volvió a quedar como estaba.
- ✅ **JVM**: adoptar un USB de rekordbox, mezclar, conservar sus ficheros aunque su análisis esté donde iría
  uno nuestro; editar, reordenar, crear, ids que esquivan sus carpetas; el editor en Robolectric.
- **Manual (pendiente)**: en el móvil, con un USB de rekordbox; luego abrirlo en rekordbox.

## M10 — Tiempo real

- Migración 0015, hub con `PgListener`, `/ws`, cliente con reconexión y resync.
- **Rust (Postgres)**: un cambio de estado de un job → evento al suscriptor correcto y no a
  otro usuario; `batch.progress` tras analizar una pista del batch.
- **JVM (MockWebServer WebSocket)**: suscribir; reconexión con *backoff*; resuscribir; resync
  REST tras reconectar.

## M11 — Subida reanudable

**Primera versión (2026-12-13):** las tarjetas "Este móvil" y "Google Drive" de la pantalla Añadir suben
archivos por `POST /ingest/upload`, de 200 MB como mucho y solo mientras la app sigue abierta. Lo que
sigue es lo que falta.

- `/uploads` (crear, PUT por trozos, estado, completar, cancelar), barrido de subidas
  abandonadas, ingress con `proxy-request-buffering: off`.
- **Rust**: offset incorrecto → 409 con el `received` real; un trozo repetido es idempotente;
  completar con hash que no coincide → 422; duplicado en la biblioteca → 200 `duplicate`.
- **JVM (MockWebServer)**: el worker reanuda desde `received` tras un corte.
- **Manual**: subir 1,5 GB por 4G cambiando a Wi-Fi a mitad.

## M12 — YouTube

**Lo que no cambia:** la descarga. La hace el servidor exactamente como ahora — `POST
/ingest/ytdlp` encola un trabajo, `yt-dlp-ingest` lo descarga con las cookies del usuario y el
PO token, lo convierte a MP3 320 y lo sube al gateway, que encola el análisis. La app es otro
cliente de ese flujo, igual que la CLI; no descarga nada por su cuenta. El único ajuste es en los
reintentos: un vídeo que YouTube da por no disponible se abandona al tercer intento, en vez de al
undécimo. Los demás errores se reintentan como siempre.

Se divide en dos entregas, cada una útil por sí sola:

- **M12a — Buscar y descargar** (depende solo de M4) — **hecho**:
  - Búsqueda (`GET /search`) con miniatura, canal y duración; pegar una URL; recibir un enlace con
    "Compartir" desde la app de YouTube.
  - Descargar uno o varios resultados, marcando los que ya tienes (`GET /ingest/ytdlp/completed`),
    y elegir a qué playlist van.
  - Lista de descargas con su estado, de "En cola" a "Lista" (ya analizada), o el motivo del fallo
    y un botón para reintentar.
  - **Decisión — la lista la da el servidor** (`GET /ingest/ytdlp`, migración `0012`) en lugar de
    guardar los trabajos en el móvil y preguntar por cada uno. Con una sola consulta, la lista
    sobrevive a cerrar la app o cambiar de teléfono e incluye lo que pidas desde la CLI. Se
    consulta cada 3 s solo con la pantalla visible y algo en marcha. M10 sustituirá esa espera.
  - **Decisión — la playlist de destino la aplica el servidor** al terminar, así que funciona
    aunque la app esté cerrada.
  - Un enlace se reduce siempre a su vídeo: uno copiado desde una playlist lleva `&list=` y haría
    que yt-dlp la descargara entera.
- **M12b — Playlists y cookies** — **hecho**, a falta de probarlo con una cuenta real:
  - Un enlace de playlist se abre con todo elegido; se quita lo que sobra y se descarga a una playlist
    con el mismo nombre. Lo que ya tienes se añade sin bajarlo otra vez.
  - **Decisión — la playlist se pide de una vez** (`POST /ingest/ytdlp/batch`): cerrar la app a mitad
    no la deja a medias.
  - "Tus playlists de YouTube": Google pide permiso en el navegador, como en la CLI, y al volver la app
    lista las playlists, también las privadas (técnico §12.2).
  - **Corregido (2026-12-13)**: antes se copiaba la sesión web desde una página dentro de la app. Con una
    cuenta real se quedaba en YouTube y no conectaba.
  - En la misma pantalla se abre la playlist de otra persona pegando su enlace, sin conectar nada.
  - Un `cookies.txt` ya solo hace falta si YouTube bloquea las descargas o un vídeo es privado. Va cifrado
    al servidor, y solo con las cookies de YouTube.
  - `GET /auth/youtube/cookies` ya solo responde a los servicios internos (cierra técnico §19.6).
  - **Limitación**: las pistas entran en la playlist según terminan, no en el orden de YouTube.
  - `bvault-android-connect/`, la app anterior que sacaba las cookies con un WebView, se retiró el
    2026-12-29.

Pruebas:

- ✅ **JVM**: el estado de una descarga recorre encolada → descargando → analizando → lista o
  fallida con su motivo; una URL ya descargada no se puede volver a elegir; se deja de consultar
  cuando no queda nada en marcha o la pantalla no se ve.
- ✅ **Rust (Postgres)**: una descarga se sigue hasta ser una pista analizada; pedir dos veces la
  misma URL la descarga una vez y sirve a las dos playlists; nadie ve ni usa lo de otro usuario.
- ✅ **Emulador con YouTube real** (`dev/local_stack.py --youtube`, 2026-12-12): compartir un enlace
  sin haber iniciado sesión, cerrar la app a mitad de la descarga, varias descargas a una playlist
  nueva, un vídeo que no existe y sin conexión.
- ✅ **JVM**: validación de un `cookies.txt` importado, sin enviar las cookies de otras webs.
- ✅ **JVM, con un Google simulado**: dar el permiso, negarlo o dejarlo a medias; respuestas que no son de
  esta petición; permiso caducado o retirado; playlists de varias páginas, con vídeos borrados.
- ✅ **Emulador** (2026-12-13): la página real de Google se abre para BeatVault; tras 45 s en el navegador,
  la respuesta cierra la pestaña y vuelve a la app. El inicio de sesión real no se ha podido probar.
- **Corregido (2026-12-13)**: con una cuenta real fallaba al volver, con un "no se puede conectar con el
  servidor" que era falso. La app hablaba con Google aún detrás del navegador, y Android 15 deja sin red a
  las apps que no están delante. Ahora vuelve primero, y los errores de Google se muestran como tales
  (técnico §12.2). Falta confirmarlo con una cuenta real.
- ✅ **Rust (Postgres)**: un lote descarga solo lo que falta; las cookies entran pero no salen; las
  anónimas no cuentan como cuenta conectada.
- ✅ **Reintentos** (bucle real del servicio con una cola simulada, 2026-12-12): un vídeo no
  disponible para al tercer intento, también contra YouTube real (65 s en lugar de varios
  minutos); si el tercero funciona, se descarga; los demás errores conservan sus 11 intentos. Es
  una comprobación puntual: `yt-dlp-ingest` aún no tiene tests en el repositorio.
- ✅ **Regresión**: un test fija las peticiones y respuestas que usa la CLI.
- ✅ **Clúster real, por la API** (2026-12-12): una descarga analizada y en su playlist en 46 s; un
  vídeo que no existe falla en 21 s.
- ✅ **App contra el clúster** (emulador, HTTPS, 2026-12-12): los seis flujos del recorrido en vídeo.
- **Manual (pendiente)**: lo mismo desde tu móvil; ingestar una playlist privada desde el móvil (M12b).

## M13 — Distribución

- CI de release firmado, `latest.json`, actualizador con verificación de `sha256`.
- **JVM**: comparación de versiones; `sha256` incorrecto → no se instala.
- **Manual**: actualizar de v1.0.0 a v1.0.1 sin perder la sesión.

---

# Fase 5 — Más fuentes de música

YouTube da un MP3 recodificado a partir de audio ya comprimido. Para pinchar interesa más el
archivo original, y por eso Soulseek está llamado a ser la vía principal. Todas las fuentes
comparten el mismo final: un archivo que entra por la ingesta actual, con su hash, su análisis y
su playlist.

## M14 — Pistas buscadas (base común)

Hoy se pide *una URL*. Importar una lista de Spotify necesita pedir *una canción*, y que el servidor se
encargue de encontrarla. Soulseek se ha hecho sin esto: una búsqueda es un trabajo, y cada descarga, otro.

- Nueva entidad **pista buscada**: artista, título, versión ("Extended Mix"), duración esperada e
  ISRC si se conocen, calidad mínima y playlist de destino. Estados: `buscando` →
  `necesita_revisión` → `descargando` → `lista` / `no_encontrada`.
- Cada fuente es un servicio aparte que reclama trabajos de la cola, como `yt-dlp-ingest`: un
  `job_kind` nuevo por fuente, sin tocar las existentes.
- Pantalla "Buscadas" en la app: qué falta, qué necesita una decisión tuya y qué ha llegado.
- **Rust (Postgres)**: transiciones de estado; pedir dos veces la misma canción no la duplica; una
  pista buscada es privada de su usuario.

## M15 — Soulseek: conexión, descarga y verificación

Cómo funciona por dentro: [técnico §12.5](technical-design.md#125-soulseek).

**Hecho y desplegado (2026-12-13):**

- Servicio `soulseek-ingest`, en el mismo pod que [slskd](https://github.com/slskd/slskd), el cliente de
  Soulseek. Solo él puede hablar con slskd.
- La pantalla Añadir enseña las fuentes en tarjetas: YouTube, Soulseek, Google Drive y Este móvil.
- Las descargas, en marcha y pasadas, tienen su propia pestaña. Se ordenan por día, fuente, peso o estado.
- Búsqueda por palabras exactas, sin IA. Los archivos iguales de varios usuarios salen como una sola
  canción, con cuántos la tienen.
- Nada se descarga solo: eliges tú, y a qué playlist va.
- Si un usuario no envía el archivo, se prueba con el siguiente, sin perder el puesto en la mejor cola. Las que
  hacen cola no frenan a las demás.
- **Verificación tras descargar, siempre y sin IA**: se decodifica entero, la duración cuadra y el espectro
  llega hasta donde debe para la calidad que dice. Si no pasa, se descarta y se prueba con otro usuario.

**Límites de la verificación**, medidos con 99 MP3 de 320 kbps y con falsos hechos a propósito:

- Un "320" o un FLAC hecho desde 128, 160 o 192 kbps se detecta: se corta en 16,5, 17,5 y 18,75 kHz.
- Hecho desde 256 kbps o desde Opus (YouTube) **no se distingue** de uno bueno.
- 8 de los 99 se rechazarían. Parecen falsos de verdad, pero no está confirmado.

**Probado con la red real (2026-12-13)**, con una cuenta creada para esto y música de licencia libre: las
descargas sin cola llegaron en 4–40 s. La verificación rechazó tres "320" que se cortaban en 15,8–16,2 kHz.
Tres que hacían cola seguían esperando al acabar la prueba.

**Falta:**

- **Decisiones tuyas**: qué carpeta compartes (ahora ninguna, y hay usuarios que bloquean a quien no comparte),
  si el tráfico sale por VPN (ahora no: los demás ven tu dirección) y si abres el puerto 50300 en el router. Tener
  una copia en la red no da derechos sobre ella.
- Mientras espera en una cola, la app dice "Descargando". Debería decir "En cola".

## M16 — Soulseek: búsqueda con IA

**Cambio de diseño (2026-12-13).** El plan era que la IA eligiera sola y descargara. Ahora el buscador es una
petición con tus palabras, la IA busca en Soulseek y **te enseña los candidatos más fiables; siempre eliges
tú**. Sirve cuando no sabes qué quieres, cuando no recuerdas el nombre, para un artista entero o para una
versión concreta.

**Hecho y desplegado (2026-12-13):**

- El modelo (DeepSeek, a través de tu LiteLLM) tiene tres herramientas: buscar en Soulseek, consultar YouTube
  para averiguar nombres, y presentar los candidatos. No puede descargar ni tocar nada más.
- Los nombres de archivo los escriben desconocidos: son datos, nunca instrucciones. Solo puede presentar
  archivos que hayan salido en sus búsquedas; el código rechaza cualquier otro.
- El formato y la calidad que pides los comprueba el código, no el modelo. Lo que no cumple se puede enseñar,
  pero marcado como "Otra calidad o formato".
- Cada candidato lleva confianza, formato, duración, cuántos lo tienen y, si hace falta, una nota.
- Se ven las búsquedas mientras se hacen, y puedes salir: sigue en el servidor.
- Si se gasta el presupuesto o la IA no responde, la app lo dice y ofrece buscar por palabras.
- Cada búsqueda guarda lo que se pidió, lo que buscó, lo que encontró y lo que elegiste, para poder medirlo.

**Medido** con `evaluate` y `evaluation/cases.json` (17 peticiones sobre un catálogo inventado, con la IA real):
**17 de 17**, 4 s y 0,005 € por petición. Se repite al cambiar el modelo, las instrucciones o las herramientas:

```
cargo run -p bvault-soulseek-ingest -- evaluate services/soulseek-ingest/evaluation/cases.json
```

**En la red real** cuesta más, porque hay miles de archivos por artista: siete peticiones salieron a 0,014 € de media
(de 0,005 a 0,027), y tardaron de 4 a 60 s; una llegó a 2 min por hacer muchas seguidas. Con un límite de 5 son unas
360 búsquedas. (LiteLLM escribe USD, pero sus precios están en euros.)

Lo que enseñó y la red simulada no podía:

- **El formato es una palabra más de la búsqueda.** "ozuna extended" no enseñaba ningún WAV entre miles de MP3;
  "ozuna extended wav" encontró 24. Ahora el código la añade.
- Sin razonar antes de responder acierta lo mismo, en la mitad de tiempo (`LLM_REASONING_EFFORT=none`).
- Si lo que pides no está, ofrece lo más parecido, como "Dudosa" y diciendo en qué se diferencia.

**Hecho cuando**, con búsquedas tuyas en la red real: la correcta sale la primera en **≥ 90 %** de las que
piden una canción concreta y está compartida, y nunca se presenta como "Muy probable" una versión que no
es. Solo puede juzgarlo quien conoce la música. Los porcentajes son una propuesta.

## M17 — Spotify: investigación

Investigación acotada (2–3 días) que termina en una decisión escrita, no en código de producción.

**Punto de partida.** La API de Spotify da *metadatos* (playlists, artista, título, duración), no
archivos de audio, y sus condiciones prohíben extraerlos. Las herramientas que "descargan de
Spotify" suelen leer la lista y bajar el audio de otro sitio. Con M14 hecho, BeatVault puede hacer
lo mismo: **Spotify dice qué quieres y Soulseek o YouTube lo consiguen.**

Parte de las respuestas ya está en la [investigación de otras fuentes](other-sources-research.md#5-spotify);
falta medir los aciertos.

Preguntas que debe responder:

- ¿Qué acceso queda disponible? Desde febrero de 2026 el modo de desarrollo
  [exige Premium y limita a cinco usuarios por aplicación](https://developer.spotify.com/blog/2026-02-06-update-on-developer-access-and-platform-security),
  y ha recortado endpoints. ¿Se pueden leer tus playlists privadas? ¿Viene el ISRC?
- Si no, ¿basta con importar un CSV exportado de la playlist?
- ¿Con cuántas pistas de tres playlists tuyas acierta el flujo de M16? ¿Y con YouTube como
  segunda opción?

**Medido (2026-12-16)**, con dos playlists públicas: una de techno actual y una de reggaetón de los 2000, que es lo que
más usarás. Decidido contigo: el audio viene de YouTube; Spotify solo dice qué temas y en qué orden.

- **Leer la playlist** sin cuenta: la página incrustada da título, artistas, duración en ms, orden y un **fragmento de
  30 s** del audio de cada tema (hasta 100 temas). No da álbum ni ISRC.
- **Buscar** en YouTube Music, sección canciones (`artista título`): salen los audios oficiales de las distribuidoras.
- **Comprobar** sin IA: el fragmento de Spotify tiene que aparecer dentro del audio del candidato. Bandas de energía
  cada 23 ms y la mejor coincidencia: la misma grabación da 0,98–0,997; otra canción, 0,65–0,86. Corte en 0,95. La
  duración no se exige: un videoclip con intro sigue valiendo si contiene la grabación.
- **Resultados**: reggaetón, **48 de 48** con la grabación exacta, 44 con la primera opción y 1 solo en YouTube
  normal; techno, 35 de 40. Ningún tema faltaba en YouTube.
- **Soulseek** como alternativa por calidad: los temas de reggaetón mirados tenían de 11 a 16 archivos en 320 o sin
  pérdida con la misma duración (±3 s).
- **Orden acordado** para cada tema: YouTube comprobado; si no, Soulseek; si no, la IA propone otras búsquedas; si
  no, eliges tú. Falta decidir si se prueba Soulseek antes que YouTube cuando hay un 320 comprobado.
- Programas de la medida: fuera del repositorio (bajan audio de terceros).

## M18 — Importar desde Spotify

Solo si M17 lo aconseja, y con el alcance que decida: elegir una playlist, ver cuáles ya tienes,
crear pistas buscadas para el resto y mantenerla sincronizada.

**Hecho (2026-12-16), salvo la sincronización:**

- **Añadir**: el buscador acepta el enlace de una playlist pública de Spotify, pegado o compartido desde la app de
  Spotify. Se ve como una de YouTube: los temas en su orden, con artistas y duración, y elegidos todos menos los ya
  descargados de esa playlist antes.
- **Servidor**: `GET /spotify/playlist?url=` lee la página incrustada (hasta 100 temas, sin cuenta). Cada tema es una
  descarga de `POST /ingest/ytdlp/batch` con `url` = su página en Spotify y `match` = título, artistas, duración y
  fragmento. yt-dlp-ingest busca con yt-dlp en las canciones de YouTube Music y luego en todos los vídeos, baja hasta
  3 candidatos de cada lista y se queda con el primero que contiene el fragmento (≥ 0,95). Sin fragmento, solo vale
  uno con el mismo título y ±3 s. El título y los artistas guardados son los de Spotify.
- **Orden**: cada tema entra en la playlist en el sitio en que se pidió, no cuando acaba de bajar
  (`job_playlists.filed_at`, migración 0017). Sirve también para las playlists de YouTube.
- **Si no está**: la descarga falla con «Not on YouTube…» y en Descargas se ofrece **Buscar en Soulseek** con
  «artistas - título», que abre la búsqueda con IA de M15. Reintentar en YouTube no se ofrece: oiría los mismos
  candidatos.
- **Falta**: mantenerla sincronizada (volver a leerla y bajar lo nuevo) y reconocer temas que ya tengas de otra
  fuente.

**Segunda versión (2026-12-17): elegir fuente tema a tema**, con el diseño aprobado en el lienzo «Importar de
Spotify»:

- **Pantalla Importar de Spotify**: un enlace de Spotify en Añadir ya no abre la lista de YouTube, sino esta pantalla.
  Arriba, el avance de las dos búsquedas a la vez (YouTube: «comprobados»; Soulseek: «en 320 o más»). Cada tema
  muestra sus dos opciones con su calidad (Opus 160, FLAC, MP3 320…) y marcada la que se usaría: Soulseek si tiene el
  tema sin pérdida o a 320 con la misma duración (±2 s); si no, YouTube si oyó la misma grabación; si no, «Elige».
  Filtros: Todos, Para decidir, Ya los tienes.
- **Detalle de un tema**: reproduce el fragmento de 30 s de Spotify y lista todo lo oído en YouTube (con su parecido)
  y los archivos de Soulseek (formato, duración, personas, si alguien está conectado). Las opciones no se pueden
  escuchar antes de bajarlas, y se dice. «Ninguna sirve» lo deja fuera.
- **Nada se baja hasta confirmar el plan** («Revisar plan» → «Confirmar y descargar»). Los temas que aún se buscan
  esperan a una segunda confirmación. Cada tema entra en la playlist en el orden de Spotify, se confirme cuando se
  confirme, y los que ya tenías de una importación anterior solo entran en la playlist.
- **En espera**: una descarga de Soulseek que nadie envía no falla: se vuelve a pedir cada 30 minutos durante 7 días
  (`jobs.run_after`, migración 0018). En Descargas tiene su pestaña, con **Bajar de YouTube ahora** (si su importación
  oyó la grabación; si no, abre el tema para elegir), **Buscar otro archivo** y **Cancelar**.
- **Servidor**: `POST /imports`, `GET /imports/{id}`, `GET /imports/{id}/tracks/{n}`, `POST /imports/{id}/plan`,
  `POST /downloads/{id}/cancel`. La comprobación de YouTube es un trabajo `youtube_check` de yt-dlp-ingest que oye los
  candidatos y no guarda nada; la descarga posterior usa el vídeo elegido sin volver a buscar. Las de Soulseek se
  guardan con el título y artistas de Spotify.
- **Medido en producción** (playlist de 100 temas): Soulseek responde unos 13 temas por minuto, y el 90 % de los
  encontrados en FLAC o 320 con la duración exacta. YouTube comprueba unos 4 temas por minuto, así que una playlist de
  100 tarda unos 25 minutos en estar entera; se puede confirmar antes con lo que haya.
- **Pruebas**: gateway `a_spotify_import_suggests_and_downloads_only_the_confirmed_plan` y
  `a_download_nobody_sent_waits_and_can_be_cancelled`; `test_spotify.py` (13); `SpotifyImportsTest`,
  `ImportViewModelTest`, `ImportScreenTest`, `DownloadsTest.whatWaitsForASoulseekUserHasItsOwnTab`.
- **Pruebas**: `test_spotify.py` (11, sin red), gateway `a_spotify_playlist_keeps_its_order_whatever_finishes_first`,
  `SpotifyLinkTest`, `AddViewModelTest.aSpotifyPlaylistIsDownloadedFromYouTubeInItsOrder`,
  `DownloadsScreenTest.aSpotifyTrackYouTubeHasNotIsLookedForOnSoulseek`. La búsqueda real se probó en el PC con el
  código del servicio: el primer tema encontrado y comprobado; en el PC YouTube niega algunas descargas (403) porque
  falta el proveedor de tokens que el servidor sí tiene.

## M25 — SoundCloud: tu cuenta, tus me gusta y su buscador

Decidido y construido el 2026-12-29. **Siempre con la cuenta de cada usuario, nunca como invitado**, y sin la API oficial: la
música se saca de la web de SoundCloud con yt-dlp, en la mejor calidad que dé cada pista. Medido ese día con una
cuenta gratuita: [investigación §9](soundcloud-research.md#9-con-cuenta-medido-el-2026-12-29).

**Entrada:** una tarjeta **SoundCloud** en Añadir, junto a «Este móvil». Al tocarla, la app pregunta al servidor si
guarda una sesión válida de ese usuario: si la hay, abre la pantalla de SoundCloud; si no la hay o caducó, abre la
ventana de inicio de sesión.

**Inicio de sesión** (técnico §12.7). El usuario solo inicia sesión, como en la web, y no exporta ni importa nada:

- Una ventana integrada en la app abre la página de SoundCloud, con **correo** o con **Google**. Las otras opciones de
  esa página (Facebook, Apple) no se ofrecen ni se prueban.
- En cuanto aparece la cookie `oauth_token` (en `m.soundcloud.com`), la app se queda solo con ella, la envía al
  servidor y borra las cookies de la ventana, antes de abrirla y al cerrarla. El servidor se la da a yt-dlp como
  `username=oauth` y el token de contraseña, que es lo único que su cliente de SoundCloud acepta (no admite usuario y
  contraseña de verdad); no hace falta un `cookies.txt`.
- **Comprobado el 2026-12-29 en el emulador (Android 16) con tu cuenta**: Google no bloqueó la ventana. El botón de
  Google de SoundCloud abre su página en una ventana aparte; al terminar, vuelve sola a SoundCloud con la sesión
  iniciada. El token dura un año y yt-dlp lo acepta: es tu misma cuenta y lee tus me gusta. La ventana tiene que
  permitir abrir ventanas nuevas (`setSupportMultipleWindows` y `onCreateWindow`), porque Google se abre en una.
- Google puede cambiar de criterio: desde 2021 dice bloquear estas ventanas, aunque hoy no lo hizo. Si un día
  aparece «Este navegador o esta aplicación pueden no ser seguros», la salida es crear una contraseña de SoundCloud
  con «¿Has olvidado tu contraseña?» y entrar con el correo. La ventana aún no lo detecta sola: Google no deja una
  señal fiable en la dirección. No se esquiva haciendo pasar la ventana por un navegador.
- La sesión va cifrada al servidor, igual que las cookies de YouTube: AES-256-GCM, columna nueva en `users`,
  migración 0019. Solo la leen los servicios internos. «Cerrar sesión de SoundCloud» la borra.
- **Si SoundCloud deja de aceptarla**, yt-dlp sigue como invitado sin dar error ([incidencia
  17120](https://github.com/yt-dlp/yt-dlp/issues/17120)). El servicio lo comprueba antes de cada lectura y cada
  descarga: si no vale, la marca como caducada y responde 428. La pantalla vuelve a abrir la ventana («SoundCloud ha
  cerrado tu sesión») y la descarga falla con ese motivo y un botón «Iniciar sesión en SoundCloud» en Descargas.

**Pantalla SoundCloud** (nativa), con tres pestañas:

- **Me gusta**: todas tus pistas con me gusta, de 200 en 200.
- **Playlists**: las tuyas, las que te gustan y las que SoundCloud te prepara. Se abren como una playlist de YouTube:
  todo lo descargable ya elegido, y se baja a una playlist de BeatVault con el mismo nombre.
- **Buscar**: el buscador de SoundCloud. También acepta un enlace pegado de una pista o una playlist, también los
  cortos `on.soundcloud.com`. Un enlace compartido desde la app de SoundCloud o pegado en el buscador de YouTube abre
  esta pantalla en él.
- Arriba de cada lista: cuántas se pueden descargar y cuántas son originales, y «Elegir todo».

Cada pista lleva carátula, título, autor y duración, y una marca que dice qué se bajaría antes de elegirla:

| Marca | Cuándo | ¿Se puede elegir? |
|---|---|---|
| **Original** | El autor permite descargarla y le quedan descargas | Sí. El formato (WAV, AIFF, FLAC, MP3…) se sabe al bajarla |
| **AAC 160** | Lo normal | Sí |
| **Baja calidad** (AAC 96, MP3 128) | El autor subió un archivo malo | Sí, avisando |
| **Ya la tienes** | Ya está en tu biblioteca | No; se añade a la playlist sin bajarla |
| **Con DRM** | Va cifrada | No |
| **Solo 30 s** | Es de Go+ | No |
| **No disponible en tu país** | SoundCloud la bloquea | No |

Si el autor la ofrece en otra web (Hypeddit, DropLoud…), la pista lleva además **Descarga de su autor**, que abre ese
enlace en el navegador. Muchas veces ahí está el WAV o el 320. Lo tienen 78 de tus primeros 124 me gusta.
Esas webs no se automatizan: cada una pide algo distinto.

**Servidor:**

- **`yt-dlp-ingest`** lee con la sesión del usuario: `GET /soundcloud/likes`, `/soundcloud/playlists`,
  `/soundcloud/playlist?url=` y `/soundcloud/search?q=`. El gateway los ofrece igual a la app (y `GET`, `PUT` y
  `DELETE /auth/soundcloud` para la sesión): ver `api/openapi.yaml`.
  - Cada usuario tiene su propio cliente de yt-dlp con sus propias cabeceras: las de yt-dlp son de clase, compartidas
    por todo el proceso, y mezclarían cuentas.
  - Usa el cliente de SoundCloud de yt-dlp, que ya resuelve el `client_id`, la cabecera de la sesión, la imitación de
    Chrome que pide DataDome, los reintentos y la paginación.
  - Pero la marca de cada pista sale del JSON de SoundCloud, no de las listas de yt-dlp. Sus listas no dicen si una
    pista se puede bajar (es lo que pide la incidencia 17120), y abrir cada pista con yt-dlp pide el enlace del
    original, que gasta el límite de abajo.
  - Ese cliente es interno de yt-dlp: la versión queda fijada y un test lo vigila al subirla.
- **Descarga**: `POST /ingest/ytdlp` y `/ingest/ytdlp/batch` con el enlace de la pista; la fuente `soundcloud` sale
  del enlace.
  - yt-dlp con la sesión (`username=oauth`) y el formato `download[ext~=mp3|wav|aiff|flac|m4a…]/bestaudio`, sin el
    original ni los avances en la segunda opción: el original si lo hay y es audio que la biblioteca lee, si no el
    mejor AAC, y nunca el avance de 30 s.
  - **Sin convertir a MP3**: el M4A o el original tal cual.
  - El DRM y los avances son fallos definitivos con su motivo, no se reintentan.
- **Ritmo de los originales**: medido, SoundCloud da 10 enlaces de original seguidos y luego responde 429 durante
  menos de un minuto. A 8 por minuto no corta nunca: 23 seguidos.
  - Antes de pedir un original, el servicio reserva turno en el gateway (`POST /internal/soundcloud/original-turn`):
    uno cada 7,5 s por cuenta, contado en Postgres, así que vale con varios pods a la vez.
  - Si aun así llega un 429, yt-dlp reintenta tres veces, a 20 s.
  - Las pistas sin original no piden turno.
- El gateway deja de aceptar cualquier dirección: solo páginas de vídeo de YouTube y de pista de SoundCloud, más lo
  elegido en una importación de Spotify (investigación §6).
- Pendiente: guardar el `client_id` de SoundCloud en la caché de yt-dlp en un volumen compartido, en vez de buscarlo
  cada pod al arrancar. Sin él funciona; solo tarda un poco más la primera lectura.
- La pista guarda `soundcloud` como fuente, y su página como origen.

**Fuera de este hito**: Go+ (sin suscripción no da nada más que 30 s), las pistas con DRM y las descargas de otras
webs.

Pruebas:

- **Emulador** (antes de construir, 2026-12-29): entrar con Google en una ventana integrada da un token que yt-dlp
  acepta.
- **JVM** (app): el cliente de la API, el token sacado de las cookies, los enlaces pegados o compartidos (también los
  cortos), los motivos de fallo; en la pantalla, solo se pueden elegir las descargables y que no tienes, una playlist
  se abre con todo elegido y va entera a una de BeatVault, los me gusta llegan de página en página, una sesión que
  SoundCloud cierra vuelve a la ventana, y la tarjeta de Añadir.
- **Rust (Postgres)**: la sesión entra cifrada y no sale hacia la app; con ella se lee como el usuario hasta que
  SoundCloud la rechaza; los turnos de original van espaciados; solo se descargan pistas de YouTube y SoundCloud.
- **yt-dlp-ingest** (sin red): la marca de cada pista; el original antes que el AAC y nunca el avance; cada usuario con
  su sesión, y una que no vale no lee como invitado; solo un original pide turno; lo que no se puede bajar ni se
  intenta.
- **Red real**, con tu cuenta, desde este PC: me gusta, playlists, una playlist, la búsqueda, un enlace a una pista, y
  dos descargas (AAC 160 y un AIFF original, con un solo turno).
- **Falta, manual**: en tu móvil, con tu cuenta: entrar, tus me gusta, una playlist entera con originales y una
  búsqueda.
