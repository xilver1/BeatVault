# BeatVault Android — Documento técnico de diseño

| | |
|---|---|
| **Estado** | En desarrollo. Qué está hecho y qué falta: [hitos](milestones.md#estado-actual) |
| **Actualizado** | 2026-12-12 |
| **Alcance** | App Android nativa (Kotlin) + cambios necesarios en backend e infraestructura |
| **Contrato de API** | [`bvault-app/api/openapi.yaml`](../../bvault-app/api/openapi.yaml) |
| **Diseño visual** | [Plan de diseño visual](visual-design-plan.md) (documento aparte) |

Este documento define cómo se construye la aplicación Android de BeatVault y qué hay que
cambiar en el backend para soportarla. Cada sección termina en decisiones concretas; las pocas
que siguen abiertas están en [§17](#17-decisiones-abiertas).

---

## Índice

1. [Decisiones de partida](#1-decisiones-de-partida)
2. [Objetivos y no-objetivos](#2-objetivos-y-no-objetivos)
3. [Arquitectura general](#3-arquitectura-general)
4. [Conectividad: Tailscale y TLS con CA propia](#4-conectividad-tailscale-y-tls-con-ca-propia)
5. [Autenticación y sesiones](#5-autenticación-y-sesiones)
6. [Contrato de API](#6-contrato-de-api)
7. [Progreso en tiempo real (WebSocket)](#7-progreso-en-tiempo-real-websocket)
8. [Subida de audio hasta 2 GB](#8-subida-de-audio-hasta-2-gb)
9. [Streaming y descarga local](#9-streaming-y-descarga-local)
10. [Exportación diferencial al USB](#10-exportación-diferencial-al-usb)
11. [Análisis](#11-análisis)
12. [Ingestión: YouTube, cookies y Google Drive](#12-ingestión-youtube-cookies-y-google-drive)
13. [Arquitectura de la app](#13-arquitectura-de-la-app)
14. [Seguridad](#14-seguridad)
15. [Distribución y actualizaciones](#15-distribución-y-actualizaciones)
16. [Testing](#16-testing)
17. [Decisiones abiertas](#17-decisiones-abiertas)
18. [Plan de implementación por fases](#18-plan-de-implementación-por-fases)
19. [Hallazgos colaterales en el código actual](#19-hallazgos-colaterales-en-el-código-actual)

---

## 1. Decisiones de partida

Tomadas por el propietario del proyecto; este documento no las reabre.

| # | Decisión |
|---|----------|
| D1 | La app Android es el cliente principal y el que aporta el valor. La CLI se mantiene como herramienta útil, no se sustituye. |
| D2 | La exportación al USB es **obligatoriamente diferencial**, y el usuario ve antes de confirmar qué hay en el USB y qué se va a añadir. Implementación en **Kotlin nativo**. |
| D3 | La app funciona en la LAN y en remoto a través de **Tailscale**. TLS con **CA propia** (raíz + certificado leaf). Nada de certificados leaf autofirmados. |
| D4 | Distribución **solo por APK**, a mano. No hay Play Store. |
| D5 | Reproducción por **streaming**, con descarga local opcional. Subida desde el móvil hasta **2 GB** por fichero. Exportación y análisis incluidos. |
| D6 | Progreso en tiempo real por **WebSocket**, sin reestructurar el backend. |
| D7 | El token se guarda **cifrado** en el dispositivo. |

---

## 2. Objetivos y no-objetivos

**Objetivos (v1)**

- Biblioteca: listar, buscar y ver el estado de análisis de cada pista.
- Playlists: crear, renombrar, añadir/quitar pistas y borrar.
- Ingestión: buscar y descargar de YouTube (vídeo y playlist), subir ficheros del móvil
  (incluidos los de Google Drive mediante el selector del sistema) y seguir el progreso en
  tiempo real.
- Reproducción por streaming con controles en segundo plano y en la pantalla de bloqueo, y
  descarga local de pistas o playlists.
- Exportación diferencial a un USB conectado por OTG, con vista previa del plan, progreso fiel,
  reanudación tras cortes y limpieza opcional de huérfanos.
- Sincronización de las cookies de YouTube (sustituye a `bvault-android-connect`, retirada el 2026-12-29).

**No-objetivos (v1)**

- Crear loops y rejillas de tempo variable. (Los cue points y el beatgrid de tempo fijo sí se
  editan, desde el 2026-12-12: §11.1.)
- Análisis de audio en el propio móvil: todo el análisis lo hace el servidor.
- Modo totalmente offline más allá de reproducir lo descargado y consultar la caché.
- Tablets y Android TV (no se bloquean, pero no se optimizan).
- Registro de cuentas desde la app (§17, decisión abierta A1).

---

## 3. Arquitectura general

```mermaid
graph LR
    subgraph phone["Android"]
        APP["BeatVault app"]
        SAF["SAF / DocumentsProvider"]
        USB[("USB OTG")]
        APP --> SAF --> USB
    end

    subgraph tailnet["Tailscale (remoto) / LAN (casa)"]
        TS(("subnet router<br/>bastion .191"))
    end

    subgraph cluster["Clúster (bvault-prod)"]
        ING["ingress-nginx<br/>192.168.0.200 :443<br/>cert. CA propia"]
        GW["gateway<br/>REST + WebSocket"]
        EB["export-builder"]
        PG[("Postgres<br/>LISTEN/NOTIFY")]
        FS[["music-store"]]
        YT["yt-dlp-ingest"]
        AW["analysis-worker"]
    end

    APP -- "HTTPS / WSS" --> TS --> ING
    ING -- "/exports" --> EB
    ING -- "/*" --> GW
    GW --> PG & FS
    EB --> PG & FS
    YT --> GW
    AW --> PG & FS
```

Puntos clave:

- La app habla con **una sola URL base** (por ejemplo `https://192.168.0.200.nip.io`). El
  ingress ya envía `/exports` al export-builder y todo lo demás al gateway.
- Desde fuera de casa el tráfico entra por el subnet router de Tailscale, que ya anuncia
  `192.168.0.192/26` (incluye la VIP `.200` de MetalLB). No hace falta ninguna ruta nueva.
- La exportación al USB sigue siendo un **reconcile en el cliente**: el servidor construye la
  "cabeza" del export (PDB, ANLZ…) y la app descarga solo lo que falta.

---

## 4. Conectividad: Tailscale y TLS con CA propia

### 4.1 Nombre de host

Se mantiene **`192.168.0.200.nip.io`**. El DNS público lo resuelve a `192.168.0.200`, y esa IP
es accesible tanto en la LAN como por la tailnet (ruta anunciada por el subnet router). No
hace falta Split DNS ni un dominio propio.

### 4.2 PKI

| Pieza | Decisión |
|------|----------|
| CA raíz | "BeatVault Server TLS Root CA". Clave EC P-256 generada **offline**, validez de 10 años. La clave está en SSM (`/lab/pki/server-tls-root-key`), que el clúster no puede leer, y debe haber una copia offline. |
| CA intermedia | Firmada por la raíz, validez de 5 años. Solo puede certificar `192.168.0.200.nip.io` y la red `192.168.0.0/24` (*name constraints*). Llega al clúster por External Secrets desde `/lab/compute/server-tls-intermediate-{chain,key}`. |
| Emisor | `cert-manager` con el `ClusterIssuer` `beatvault-ca`. Manifiestos en `bvault-manifests/apps/cert-manager/` y `networking/cert-manager/`. |
| Leaf | Lo piden las anotaciones del ingress del gateway, para `192.168.0.200.nip.io`. Validez de 90 días con renovación automática a los 60. |
| Ingress | `tls:` con el Secret `gateway-tls`. **Sin redirección desde HTTP** mientras la CLI use HTTP. |

✅ Montada el 2026-12-12. Es independiente de la "BeatVault Enterprise Root CA", que da al clúster
acceso a AWS: ninguna puede firmar por la otra. El rol `lab-k8s-workload` lee los parámetros de SSM
uno a uno, así que cada parámetro nuevo hay que añadirlo a su política de IAM.

> ¿Por qué no Let's Encrypt? Exigiría un dominio público propio y el reto DNS-01. Si en el
> futuro hay dominio, el cambio es solo de `ClusterIssuer`: la app seguiría funcionando porque
> confía en las CA del sistema **además de** la propia (§4.3).

### 4.3 Confianza en la app (sin instalar nada en el móvil)

Desde Android 7, las apps no confían en las CA que instala el usuario. En vez de pedir a cada
usuario que instale la raíz, **la raíz se empaqueta en el APK**:

```xml
<!-- res/xml/network_security_config.xml -->
<network-security-config>
    <base-config cleartextTrafficPermitted="false">
        <trust-anchors>
            <certificates src="system" />
            <certificates src="@raw/beatvault_root_ca" />
        </trust-anchors>
    </base-config>
</network-security-config>
```

- Esto se aplica a OkHttp, WebSocket y Media3 (todos usan el stack de red de la plataforma).
- **No hay tráfico en claro**: `cleartextTrafficPermitted="false"` en todos los builds. En el
  build `debug` se puede añadir un `domain-config` para un servidor de desarrollo local.
- **Pinning:** no se fija el leaf, que rota cada 60 días. La confianza ya queda acotada a
  "CA del sistema + nuestra raíz".
- **Si un usuario usa otro servidor BeatVault** con otra CA: en v1 no está soportado. Si llega
  a hacer falta, se añade la importación de una raíz adicional en Ajustes, guardada en
  almacenamiento privado, con un `X509TrustManager` compuesto.

### 4.4 Acceso de otras personas por Tailscale

La política actual (`bvault-infra/tailscale/policy.hujson`) concede `autogroup:member → *`. Si
otras personas se unen a la tailnet para usar BeatVault, **tendrían acceso a todo el
laboratorio** (SSH, Proxmox…). Cambio necesario antes de invitar a nadie:

```hujson
"groups": {
    "group:beatvault-users": ["amigo1@example.com", "amigo2@example.com"],
},
"grants": [
    // el propietario: todo (regla actual, restringida a su usuario en vez de autogroup:member)
    { "src": ["propietario@example.com"], "dst": ["*"], "ip": ["*"] },
    // usuarios de BeatVault: solo HTTPS a la VIP del ingress
    { "src": ["group:beatvault-users"], "dst": ["192.168.0.200/32"], "ip": ["tcp:443"] },
    // CI: sin cambios
]
```

Alternativa a valorar: compartir el nodo con usuarios externos (*node sharing*) en lugar de
invitarlos como miembros. Ver §17, decisión A2.

---

## 5. Autenticación y sesiones

### 5.1 Situación actual

- `POST /auth/login` devuelve `{token, user_id, expires_at}`. El token es opaco (256 bits) y en
  la base de datos solo se guarda su SHA-256.
- El TTL es fijo (`SESSION_TTL_SECONDS`, 30 días por defecto) y **no existe renovación**: el día
  31 la app tendría que volver a pedir la contraseña.
- La app Connect, ya retirada, guardaba **usuario y contraseña en claro** en SharedPreferences.

### 5.2 Diseño: expiración deslizante (*sliding expiration*)

Es la opción más sencilla que resuelve el problema sin introducir refresh tokens:

- Cada petición autenticada que llega con una sesión válida **a la que le queda menos de la
  mitad del TTL** la extiende hasta `now() + TTL`. Mientras el usuario abra la app al menos una
  vez cada 15 días, no vuelve a ver la pantalla de login.
- Se implementa **en un único sitio**, `bvault-meta::lookup_session`, que ya comparten el
  gateway y el export-builder:

  ```sql
  -- 1. validar (igual que hoy)
  select user_id, expires_at from sessions
   where token_hash = $1 and expires_at > now();

  -- 2. solo si queda menos de la mitad del TTL: extender (no escribe en cada petición)
  update sessions
     set expires_at = now() + make_interval(secs => $2),
         last_seen_at = now()
   where token_hash = $1
     and expires_at < now() + make_interval(secs => $2 / 2);
  ```
- El export-builder necesita la misma `SESSION_TTL_SECONDS` en su ConfigMap.
- **Tope absoluto opcional** (`SESSION_MAX_AGE_SECONDS`, por defecto 365 días desde
  `created_at`) para que un token robado no viva indefinidamente.

### 5.3 Sesiones por dispositivo

Migración `0013_sessions_device.sql`: columnas `device_name text`, `last_seen_at timestamptz`
y `id uuid` (identificador público de la sesión, distinto del hash del token).

Endpoints nuevos:

| Endpoint | Uso |
|----------|-----|
| `GET /auth/me` | Validar la sesión al arrancar la app; devuelve usuario y `expires_at` actualizado. |
| `GET /auth/sessions` | Listar los dispositivos con sesión abierta. |
| `DELETE /auth/sessions/{id}` | Cerrar la sesión de un móvil perdido. |

`POST /auth/login` acepta un campo opcional `device_name` (por ejemplo, "Pixel 8 de Fernando").

### 5.4 Almacenamiento en el dispositivo

- **Solo se guarda el token**, nunca la contraseña.
- Se cifra con **Tink** (AEAD AES-256-GCM) con la clave envuelta en el **Android Keystore**, y
  se persiste en **DataStore**. `EncryptedSharedPreferences` (`androidx.security:security-crypto`)
  está deprecada, así que no se usa.
- Backup desactivado para ese fichero (`dataExtractionRules` lo excluye): un token restaurado
  en otro móvil no podría descifrarse de todas formas, porque la clave del Keystore no viaja.
- **401 en cualquier llamada** → se borra el token y se navega al login, conservando la URL del
  servidor y el usuario. Lo gestiona un `Authenticator`/interceptor de OkHttp centralizado.

---

## 6. Contrato de API

La especificación formal está en **[`bvault-app/api/openapi.yaml`](../../bvault-app/api/openapi.yaml)**
(OpenAPI 3.1). Cubre:

- **Todo lo que existe hoy**, extraído del código del gateway y del export-builder.
- **Lo que propone este documento**, marcado con `x-bvault-status: proposed`.

La app se desarrolla contra la especificación objetivo. Los modelos Kotlin se escriben a mano
con `kotlinx.serialization` (son pocos y así se controla la nulabilidad). La spec se usa para
**tests de contrato** (§16).

### 6.1 Convenciones

- Errores: siempre `{"error": "<mensaje>"}` con el código HTTP correspondiente (400, 401, 404,
  409, 413, 500). Los 404 se usan también para "no es tuyo", para no revelar si existe.
- Fechas: RFC 3339 en UTC.
- Identificador de pista: `hash`, 16 caracteres hex en minúscula (xxh3-64 de la muestra de
  1 MiB + longitud; ver `bvault-hash`).
- Paginación: `limit`/`offset` (ya existe en `/tracks`).

### 6.2 Resumen de cambios de API

| Prioridad | Endpoint | Cambio | Motivo |
|-----------|----------|--------|--------|
| P0 | `GET /auth/me`, `GET/DELETE /auth/sessions` | Nuevo | §5 |
| P0 | `GET /tracks/{hash}/raw` | Soporte de `Range`, `Content-Type` real y `Content-Length` | Seek en el streaming y descargas reanudables (§9) |
| P0 | `POST/PUT/GET/DELETE /uploads…` | Nuevo (subida reanudable) | 2 GB desde el móvil (§8) |
| P0 | `GET /ws` | Nuevo (WebSocket) | Progreso en tiempo real (§7) |
| ✅ M7 | `POST /exports` | Acepta contenido explícito (`playlists` con hashes + `track_ids`) y devuelve `skipped`; `Staging` lleva `hash` (xxh3) | Exportación acumulativa con ids estables y diff fiable (§10) |
| ✅ M7 | `POST /exports/inspect` | Nuevo: lee un `export.pdb` existente | Adoptar USB sin `state.json` (§10.3) |
| ✅ M7 | `GET /exports/{id}/manifest`, `/files/*` | Renuevan el TTL al usarse | Reanudación (§10.7) |
| ✅ M9 | `POST /tracks/lookup` | Nuevo: metadatos de una lista de hashes | Mostrar qué hay en el USB (§10.3) |
| ✅ M4 | `GET /playlists/{id}/tracks` | Nuevo: pistas de una playlist con metadatos | Evitar N+1 peticiones |
| ✅ M4 | `PATCH /playlists/{id}` | Nuevo: renombrar y cambiar la descripción | No existía |
| ✅ M4 | `TrackView` | Añade `analysis_status` y `format` (`artist`, pendiente: hoy no se distingue el artista real del canal de YouTube) | Estado de análisis en la UI (§11) |
| P1 | `GET /ytdlp/playlist`, `GET /ytdlp/my-playlists` | Nuevo: expandir playlists con yt-dlp y cookies | Prescindir de Google OAuth en Android (§12) |
| P1 | `GET /auth/youtube/status` | Nuevo: estado de las cookies | Avisar cuando caducan (§12) |
| P1 | `GET/PUT /tracks/{hash}/marks` | Nuevo: cue points y beatgrid del usuario | Editarlos y exportarlos (§11.1) |
| P1 | Onda de detalle de una pista | Nuevo: 150 columnas por segundo | Colocar un cue con precisión (§11.1) |
| P2 | `PATCH /tracks/{hash}`, `DELETE /tracks/{hash}` | Nuevo | Editar el título y quitar de la biblioteca |
| P2 | `GET /auth/youtube/cookies` | Restringir a clave interna | Hoy devuelve las cookies en claro a cualquier token del usuario (§14) |

---

## 7. Progreso en tiempo real (WebSocket)

### 7.1 Principio: el WebSocket no añade estado nuevo

Hoy el estado ya vive en Postgres (tabla `jobs`) y en el artifact store (pista analizada = su
`analysis.json` existe). El WebSocket solo **notifica cambios**. Si la conexión se cae, la app
reconstruye el estado con los endpoints REST de siempre (`/batches/{id}`, `/jobs/{id}`).

### 7.2 Fuente de eventos: Postgres `LISTEN/NOTIFY`

Así no se toca el analysis-worker:

1. **Migración `0015_job_notify.sql`**: un trigger `AFTER INSERT OR UPDATE OF status ON jobs`
   que llama a
   `pg_notify('bvault_jobs', json_build_object('id', NEW.id, 'kind', NEW.kind, 'status', NEW.status, 'dedup_key', NEW.dedup_key, 'user_id', NEW.payload->>'user_id', 'error', NEW.last_error)::text)`.
   Cualquier servicio que cambie un job (worker, gateway, yt-dlp a través del gateway) emite el
   evento automáticamente.
2. **Progreso intra-job** (porcentaje de descarga de yt-dlp, fase del análisis): no se guarda
   en la tabla. Se emite `pg_notify('bvault_progress', …)` directamente:
   - yt-dlp: nuevo `POST /internal/jobs/{id}/progress {percent, phase}` que llama el *progress
     hook* de yt-dlp (con un máximo de 1 evento/s). El gateway hace el `NOTIFY`.
   - analysis-worker (fase 2, opcional): `select pg_notify('bvault_progress', …)` en cada fase
     (decodificando → tempo → waveform → escribiendo). Es una línea por fase y no cambia el
     esquema.

### 7.3 Hub en el gateway

- Una tarea (`PgListener` de sqlx) escucha `bvault_jobs` y `bvault_progress` y reenvía a un
  `tokio::sync::broadcast`.
- `GET /ws` (axum `WebSocketUpgrade`), autenticado con `Authorization: Bearer` igual que REST
  (OkHttp permite cabeceras en el handshake).
- Cada conexión mantiene sus **suscripciones** y filtra:
  - Jobs `yt_dlp_ingest` → por `payload.user_id`.
  - Jobs `analysis` (no tienen usuario: son por contenido) → por hash, solo si el hash está en
    `user_tracks` del usuario. Se resuelve al suscribirse y se cachea en la conexión.
  - Batches → al suscribirse se cargan los hashes del batch. Cada evento `analysis` de uno de
    esos hashes dispara un recálculo de `done/failed` (las mismas consultas que
    `/batches/{id}`, acotadas a ese batch) y se envía `batch.progress`.
- Ping cada 25 s (el `proxy-read-timeout` de nginx es de 60 s por defecto). Ingress con
  `nginx.ingress.kubernetes.io/proxy-read-timeout: "3600"` para la ruta `/ws`.

**Limitación con varias réplicas:** con dos réplicas del gateway, cada réplica tiene su propio
`LISTEN`, así que todas reciben todos los eventos. Funciona sin *sticky sessions*.

### 7.4 Protocolo (JSON por mensaje)

Cliente → servidor:

```json
{"op": "subscribe",   "topics": ["batch:6f1c…", "job:1234", "track:ab12cd34ef56ab78", "user"]}
{"op": "unsubscribe", "topics": ["batch:6f1c…"]}
```

`user` = todos los jobs de ingestión del usuario y el estado de sus cookies.

Servidor → cliente:

```json
{"type": "job.status",     "job_id": 1234, "kind": "yt_dlp_ingest", "status": "running"}
{"type": "job.progress",   "job_id": 1234, "phase": "downloading", "percent": 42.5}
{"type": "job.status",     "job_id": 1234, "kind": "yt_dlp_ingest", "status": "succeeded", "track_hash": "ab12…"}
{"type": "track.analysis", "hash": "ab12…", "status": "running"}
{"type": "batch.progress", "batch_id": "6f1c…", "total": 120, "done": 37, "failed": 1, "complete": false}
{"type": "youtube.cookies","status": "expired"}
{"type": "resync"}
```

- `resync` = el servidor perdió eventos (por ejemplo, reconexión del `PgListener`). El cliente
  vuelve a consultar por REST todo lo que tenga suscrito.
- `track_hash` en el éxito de un job de yt-dlp: ✅ hecho en M12a. La migración
  `0012_ytdlp_downloads.sql` añade `result jsonb` a `jobs`, y el servicio Python reenvía en
  `POST /internal/jobs/{id}` el hash que recibe de `/ingest/upload`:
  `{"ok": true, "result": {"hash": "…"}}`.

### 7.5 Cliente

- Un único `WebSocket` de OkHttp por proceso, con un `StateFlow<ConnectionState>` y reconexión
  con *backoff* exponencial (1 s → 30 s, con jitter).
- Al reconectar se reenvían todas las suscripciones y se hace un **resync REST**.
- Se mantiene vivo mientras haya pantallas observando o trabajo en primer plano (subida,
  ingestión de una playlist). Sin observadores, se cierra a los 60 s.
- **Sin WebSocket no hay push con la app cerrada.** Para "avísame cuando termine de analizarse
  la playlist" se usa un `Worker` de WorkManager que sondea `/batches/{id}` cada 15 min (el
  mínimo del sistema) y lanza una notificación local. No se usa FCM, por coherencia con D4 y
  para no depender de Google.

### 7.6 Qué hace "fiel" cada barra de progreso

| Barra | Fuente | Granularidad |
|-------|--------|--------------|
| Subida de fichero | Bytes enviados (cliente) | Byte |
| Descarga de yt-dlp | `job.progress` (hook de yt-dlp) | ~1 s |
| Análisis de un lote | `batch.progress` | Pista (+ fase en la fase 2) |
| Construcción del export | Indeterminada en v1 (`POST /exports` es síncrono) | — |
| Transferencia al USB | Bytes escritos (cliente) | Byte |

---

## 8. Subida de audio hasta 2 GB

### 8.1 Por qué el endpoint actual no sirve

`POST /ingest/upload` es un multipart de una sola petición, con un límite de 200 MiB en el
gateway y en el ingress. Además:

- ingress-nginx **guarda en disco el cuerpo entero** antes de enviarlo al gateway
  (`proxy-request-buffering` está activo por defecto), así que 2 GB acabarían en el disco del
  pod del controller.
- El gateway escribe el temporal en `std::env::temp_dir()`, es decir, en la capa escribible del
  contenedor. Después lo *copia* al music-store, porque `rename` entre sistemas de ficheros
  falla.
- Un corte de red a mitad de 2 GB por datos móviles obliga a empezar de cero.

### 8.2 Diseño: subida reanudable por trozos

Protocolo propio, inspirado en *tus* pero mínimo:

```
POST   /uploads                      {filename, size, hash?, title?, artist?}
       → 201 {upload_id, chunk_size, received: 0}
       → 200 {status: "duplicate", track}         si hash ya está en tu biblioteca

PUT    /uploads/{id}                 Content-Range: bytes 0-8388607/2147483648
       cuerpo: el trozo (≤ chunk_size)
       → 200 {received: 8388608}

GET    /uploads/{id}                 → {received, size, expires_at}   (para reanudar)

POST   /uploads/{id}/complete        → 200 IngestResult (hash, título…) + encola análisis
DELETE /uploads/{id}                 → 204 (cancelar)
```

Reglas:

- `chunk_size` = 8 MiB. Cada PUT es pequeño, así que **no hace falta subir los límites del
  ingress**: basta con 16m en estas rutas, y `/ingest/upload` mantiene 200m para yt-dlp.
- `Content-Range` debe empezar exactamente en `received`. Si no, el servidor responde `409`
  con el `received` real (idempotente ante reintentos).
- Los datos parciales se guardan en `music-store/.incoming/{upload_id}.part`, **en el mismo
  volumen** que el raw store, así que la finalización es un `rename`, no una copia. Junto a
  ellos va un `{upload_id}.json` con `{user_id, filename, size, received, hasher_state?}`.
- El hash (xxh3 de los primeros 1 MiB + la longitud) **solo necesita el primer MiB y el
  tamaño**, así que se calcula en `complete` leyendo 1 MiB. No hace falta mantener estado de
  hashing entre trozos.
- Tamaño máximo `MAX_UPLOAD_BYTES` = 2 GiB (configurable). `POST /uploads` rechaza con `413` si
  se supera.
- Expiración: las subidas sin actividad durante 24 h se barren (el mismo patrón que el sweeper
  del export-builder).
- **Deduplicación previa:** la app calcula el hash en local (lee 1 MiB) y lo manda en
  `POST /uploads`. Si la pista ya está **en la biblioteca del usuario**, no se sube nada. Si
  existe en el store pero es de otro usuario, se sube igual: no se enlaza por hash ajeno, para
  no filtrar la existencia de ficheros de otros usuarios.
- `/ingest/upload` se mantiene tal cual para yt-dlp-ingest y la CLI.

### 8.3 Cliente

- Selector: `ACTION_OPEN_DOCUMENT` con `audio/*` y multi-selección. Funciona con almacenamiento
  local, tarjeta SD y **proveedores en la nube como Google Drive** (ver §12.4).
- Por cada fichero se crea un `CoroutineWorker` de WorkManager (único por URI) con
  `setForeground()` y tipo de foreground service `dataSync`. Restricción configurable: "solo por
  Wi-Fi" (activada por defecto para ficheros de más de 100 MB).
- El estado (`upload_id`, `received`) se persiste en Room. Si el proceso muere, al relanzarse
  hace `GET /uploads/{id}` y continúa.
- `takePersistableUriPermission` sobre cada URI para poder reanudar tras un reinicio.
- La notificación muestra el progreso agregado (n de m ficheros, bytes).

---

## 9. Streaming y descarga local

### 9.1 Cambios en el servidor (`GET /tracks/{hash}/raw`)

Hoy devuelve el fichero completo como `application/octet-stream`, sin `Content-Length` ni
`Range`. Para el streaming hace falta:

- `Accept-Ranges: bytes` y respuestas `206 Partial Content` (con `tower_http::services::ServeFile`
  se consigue casi sin código).
- `Content-Type` real según la extensión (`audio/mpeg`, `audio/flac`, `audio/wav`,
  `audio/aiff`, `audio/mp4`).
- `ETag` = hash de la pista (el contenido es inmutable) y `Cache-Control: private, max-age=31536000, immutable`.

### 9.2 Reproductor

- **Media3** (`ExoPlayer` + `MediaSessionService`): controles en la notificación, la pantalla
  de bloqueo, los auriculares y Android Auto (este último gratis, aunque no es objetivo).
- `DefaultHttpDataSource.Factory` (sobre OkHttp, con `OkHttpDataSource`) que añade el
  `Authorization` en cada petición.
- **Caché de streaming:** `SimpleCache` de Media3 con un LRU de 1 GB (configurable), para no
  volver a descargar la misma pista en una sesión de escucha.
- Cola: una playlist entera o una selección. Aleatorio y repetición. Sin crossfade en v1.
- Si la pista está descargada (§9.3), el `MediaItem` apunta al fichero local.
- **Visualización:** se puede pintar la forma de onda a partir de `analysis.json` (ya contiene
  la waveform). Requiere un endpoint `GET /tracks/{hash}/waveform` con una versión reducida
  (por ejemplo, 1000 puntos). Es P2.

### 9.3 Descarga local

- Destino: **`MediaStore.Audio`**, en `Music/BeatVault/` (visible para otras apps y no se borra
  al desinstalar). Alternativa por ajuste: almacenamiento privado de la app.
- Nombre del fichero: `{título saneado} [{hash[0..8]}].{ext}`.
- Con `Range`, las descargas son reanudables. Igual que las subidas, va por WorkManager con
  `dataSync`.
- Room guarda `hash → uri local`, y "Descargar playlist" descarga solo lo que falta.
- Verificación: al terminar se calcula el xxh3 (1 MiB + longitud) y se compara con el hash.

---

## 10. Exportación diferencial al USB

Es la funcionalidad central de la app. Esta sección define el modelo de datos, el algoritmo de
diff, la vista previa, la escritura segura y la reanudación.

### 10.1 La dicotomía que se descartó

Había dos maneras de escribir en el USB desde Android:

- **(a) Reutilizar la lógica Rust** de `bvault-transfer` compilándola como librería nativa
  (`.so`) y llamándola desde Kotlin por JNI/UniFFI. Una sola implementación para la CLI y la
  app, pero hay que compilar Rust para cada ABI de Android y pasar los `content://` de SAF a
  través de JNI.
- **(b) Kotlin nativo**: reimplementar en Kotlin el bucle de reconcile (≈200 líneas de lógica),
  hablando directamente con SAF.

**Se elige (b)** (D2). La lógica es pequeña, el protocolo es HTTP + JSON y SAF se usa mucho
mejor desde Kotlin. La parte compleja del formato (PDB/ANLZ) **se queda en el servidor** y no
se reimplementa.

### 10.2 Modelo del USB

Un export de BeatVault deja en el USB:

| Ruta | Tipo | Identidad |
|------|------|-----------|
| `Contents/{hash}.{ext}` | Audio | **Contenido**: el nombre *es* el hash, así que es estable entre exports |
| `PIONEER/rekordbox/export.pdb` | Base de datos | Se regenera en cada export |
| `PIONEER/rekordbox/exportLibrary.db` | Base de datos (Device Library Plus) | Se regenera en cada export |
| `PIONEER/DeviceLibBackup/*.json` | Auxiliar | Se regenera en cada export |
| `PIONEER/DEVSETTING.DAT`, `PIONEER/djprofile.nxs` | Auxiliar | Casi constante |
| `PIONEER/USBANLZ/P{nnn}/{id:08X}/ANLZ0000.{DAT,EXT,2EX}` | Análisis | **Posicional**: depende del id de la pista dentro del export |
| `BVAULT/state.json` | **Nuevo**: estado del USB | Lo escribe la app al terminar |

**Semántica: exportar es acumulativo.** Exportar **nunca** hace desaparecer del USB una
playlist que el usuario no ha quitado explícitamente. Si hoy exportas A y mañana B, el USB
queda con A y B. Las operaciones posibles sobre un USB son:

| Operación | Efecto |
|-----------|--------|
| **Añadir** playlist | Entra en el USB con su contenido actual en el servidor |
| **Actualizar** playlist ya presente | Su contenido en el USB pasa a ser el actual del servidor (pistas añadidas y quitadas) |
| **Mantener** (por defecto) | Se queda exactamente como estaba en el USB, aunque haya cambiado en el servidor |
| **Quitar** playlist | Deja de aparecer en el CDJ; su audio solo se borra si se marcan los huérfanos |
| **Editar** playlist (M24) | Cualquiera del USB, la haya hecho BeatVault o rekordbox: quitar pistas, cambiarlas de orden, añadir de la biblioteca o de las que ya hay en el USB |
| **Nueva** playlist (M24) | Hecha a mano en la app, mezclando pistas de la biblioteca y del USB |

Una playlist editada sigue ligada a la del servidor, si lo estaba: "Actualizar" la deja otra vez igual que
la del servidor y descarta la edición.

Una misma pista en varias playlists ocupa espacio **una sola vez** (`Contents/{hash}`).

### 10.2.1 Por qué se regenera la base de datos en vez de editarla

El resultado es el mismo que editar la base de datos del USB, pero se consigue
**regenerándola entera a partir del estado fusionado** (lo que ya había + los cambios), no
modificando el fichero existente:

- `export.pdb` (lo que lee el CDJ) es un formato de páginas de 4096 bytes con montículos de
  filas, cadenas con offsets e índices. Editarlo en su sitio implica reescribir páginas, índices
  y punteros. Es un parser y un editor completos, con mucho riesgo de corromper el USB.
- Ya tenemos un generador byte a byte verificado. Si se le pasa la descripción completa del USB
  (todas las playlists, ids de pista incluidos), el resultado es determinista y correcto por
  construcción.
- `export.pdb` **no está cifrado**. `exportLibrary.db` sí (SQLCipher), pero con una **clave
  universal y estática**: la misma que usa rekordbox para su `master.db`, no ligada al USB, al
  dispositivo ni al usuario (ver `bvault-core/src/device_library.rs`). Solo cambiaría si una
  versión futura de rekordbox la rotase, y en ese caso solo afectaría a la *generación* de ese
  fichero, no a la lectura del estado del USB, que no depende de él (§10.3).
- Lo único que hace falta es **saber con certeza qué hay en el USB**. Eso es `state.json`, con
  la lectura del PDB como respaldo.

**Ids de pista estables.** Para que añadir playlists no obligue a reescribir los ficheros de
análisis ya presentes (sus rutas dependen del id), el export **conserva los ids que ya tienen
las pistas en el USB** y asigna `max(id) + 1…` a las nuevas. El generador (`build.rs`) pasa de
asignar `i + 1` a usar los ids que recibe. Al quitar pistas quedan huecos en la numeración; hay
que **verificar en un CDJ real** que los huecos se aceptan (§16). Si no se aceptan, el respaldo
es compactar los ids, lo que reescribe los ANLZ desde el primer hueco.

### 10.3 `BVAULT/state.json`

Es la fuente de verdad del contenido BeatVault del USB. Lo escribe la app **justo antes** de
escribir `export.pdb` (un `state.json.pending` que pasa a `state.json` tras escribir el PDB), y
así la próxima vez se sabe qué hay en el USB sin tener que parsear nada.

```json
{
  "format": 1,
  "server": "https://192.168.0.200.nip.io",
  "user_id": "3c0e…",
  "exported_at": "2026-12-11T18:30:00Z",
  "app_version": "1.0.0",
  "tracks": {
    "ab12cd34ef56ab78": {"id": 1, "path": "Contents/ab12cd34ef56ab78.flac"},
    "cd34ef56ab78ab12": {"id": 2, "path": "Contents/cd34ef56ab78ab12.mp3"}
  },
  "playlists": [
    {
      "source_id": "6f1c…",
      "name": "Techno Peak",
      "hashes": ["ab12cd34ef56ab78", "cd34ef56ab78ab12"],
      "synced_at": "2026-12-11T18:30:00Z"
    }
  ],
  "files": {
    "PIONEER/rekordbox/export.pdb": {"size": 245760, "hash": "9f…"}
  }
}
```

- `playlists[].hashes` es la **instantánea** que hay en el USB. Comparándola con la playlist
  actual del servidor (`source_id`), la app muestra "Techno Peak: +5 / −1 desde la última
  sincronización".
- **USB de otro usuario o servidor** (no coinciden `server`/`user_id`): aviso, con la opción
  "Sustituir contenido BeatVault de este USB". No se mezclan bibliotecas de usuarios distintos.
- **USB sin `state.json` pero con `export.pdb`** (exportado con la CLI o antes de esta versión):
  la app sube el `export.pdb` (pocos cientos de KB) a `POST /exports/inspect`. El servidor lo
  parsea en Rust (ampliando el lector que ya existe en `validate.rs`/`pdbdiff`) y devuelve las
  playlists, las pistas, sus ids y sus rutas. Las pistas cuya ruta es `Contents/{hash}.{ext}`
  con un hash de la biblioteca del usuario se adoptan, y la app reconstruye `state.json` en el
  siguiente export. La parte que no se puede adoptar se trata como contenido ajeno (siguiente
  punto).
- **USB con contenido ajeno** (un export de rekordbox, o pistas que no están en la biblioteca
  del usuario): desde M24 **se conserva** (§10.3.2). Solo se rechaza un `export.pdb` que el
  servidor no sabe leer.
- **CDJ y la carpeta `BVAULT/`:** los reproductores Pioneer ignoran las carpetas desconocidas
  en la raíz. Hay que verificarlo en un CDJ real en la fase de pruebas (§16).

### 10.3.2 Pistas conservadas (M24)

Las pistas que puso otro programa se quedan como están y se pueden usar en cualquier playlist:

- **En `state.json`** (`format: 2`): `kept: [{id, path, title, artist, analyze_path, artwork}]`. Las
  playlists las nombran `kept:<id>` entre sus hashes. Una app que solo conoce el formato 1 ve un USB "de
  una versión más nueva" y no lo toca, porque perdería esas pistas.
- **Se adoptan** al leer un USB sin `state.json`: `/exports/inspect` devuelve además la ruta del análisis,
  la portada y el artista de cada pista, y las que no son del usuario pasan a `kept`.
- **Al exportar**, la app envía `keep: [ids]` y el `export.pdb` actual del USB en base64 (`stick_pdb`). El
  servidor lee de él las filas enteras (`bvault_core::read_kept`) y las vuelve a escribir **byte a byte**,
  cambiando solo los ids de artista, álbum, género, sello, tono y portada, que se renumeran al juntarlas con
  las nuestras. Su audio, sus ANLZ y su portada no se copian ni se tocan; tampoco entran en el manifest.
  `exportLibrary.db` también las lleva, con su análisis y su portada.
- **Su perfil se queda**: con pistas que conservar, el export no trae `DEVSETTING.DAT` ni `djprofile.nxs`
  (nombre del DJ y ajustes del reproductor).
- **Nunca se borran**: la limpieza de huérfanos se salta sus ficheros, aunque su nombre parezca nuestro
  (rekordbox también usa `USBANLZ/P{nnn}/{8 hex}/`). Siguen en el USB aunque no estén en ninguna playlist.
- **Ids**: conservan el suyo. Los nuevos empiezan después de todos, y se salta cualquier id cuya carpeta de
  análisis ya use una pista conservada.
- **Límites**: las carpetas de playlists de rekordbox se aplanan (sus playlists quedan sueltas), y dos
  playlists con el mismo nombre en carpetas distintas pasan a "Nombre" y "Nombre (2)". `exportExt.pdb`
  (etiquetas de rekordbox) se deja como estaba: los ids que usa no cambian, y los CDJ-2000 y XDJ-700 no lo
  leen.

### 10.3.1 Fusión: cómo se calcula el contenido final

La fusión ocurre **en la app**, que es la que conoce el USB. Después se pide al servidor que
construya exactamente ese contenido:

```
estado = leer state.json (o /exports/inspect)
para cada playlist del USB según la acción elegida:
    mantener   → hashes = instantánea del USB
    actualizar → hashes = GET /playlists/{source_id}/hashes
    quitar     → se descarta
para cada playlist añadida → hashes = GET /playlists/{id}/hashes
ids  = ids existentes en estado.tracks; las pistas nuevas reciben max(id)+1…
POST /exports { playlists: [{name, hashes, source_id}], track_ids: {hash: id} }
```

- El servidor **valida** que todos los hashes estén en la biblioteca del usuario y analizados.
  Los que no (por ejemplo, una pista que se borró de la biblioteca pero sigue en la instantánea
  de una playlist "mantenida") se devuelven en `skipped` con el motivo, y el plan lo muestra:
  "2 pistas de 'Warm Up' ya no están en tu biblioteca y se quitarán del USB".
- **Nombres duplicados** (una playlist nueva con el mismo nombre que una "mantenida" pero de
  otro `source_id`): la app añade un sufijo " (2)" y lo avisa en el plan.
- **Varios USB:** cada uno lleva su propio `state.json`, así que son independientes.

### 10.4 Cambios necesarios en el servidor

Hechos en M7 (2026-12-12).

1. ✅ **Hash en las entradas `Staging` del manifest.** Antes solo las entradas `Raw` llevan hash. Se
   añade `Source::Staging { hash: Option<String> }`, con el xxh3-64 del fichero completo en hex
   (no la muestra de 1 MiB: son ficheros pequeños).
   - Es retrocompatible: el serde de la CLI ignora el campo si no lo conoce (el tag `kind` sigue
     igual).
   - **Corrige un bug** de la CLI en escritorio (ver §19.1): se saltaba un fichero
     `Staging` si tiene el mismo *tamaño*, y `export.pdb` y `exportLibrary.db` crecen en páginas
     de 4096 bytes, así que es habitual que un PDB nuevo mida lo mismo que el viejo y **no se
     escriba**.
2. ✅ **`POST /exports` con contenido explícito.** Además de `playlist_ids` (que se mantiene para
   la CLI), acepta `playlists: [{name, hashes, source_id?}]` y `track_ids: {hash: id}`. Así el
   USB puede llevar instantáneas que ya no coinciden con el servidor, y los ids se conservan
   (§10.2.1). Responde con el manifest más `skipped: [{hash, reason}]`.
3. ✅ **Ids de pista explícitos en el generador.** `build_export` usa los ids recibidos en vez de
   `i + 1`; las pistas sin id recibido toman `max + 1…` en un orden determinista (por hash).
   Resuelve además que `resolve_hashes` no tenga `ORDER BY` (§19.3).
4. ✅ **`POST /exports/inspect`.** Recibe un `export.pdb` y devuelve las playlists y las pistas
   (id, ruta, título). El lector es `bvault-core/src/reader.rs`.
5. ✅ **TTL por inactividad.** Leer el manifest o un fichero renueva la exportación: se toca la fecha del
   fichero `owner` de su directorio, y el sweeper borra las que llevan 24 h sin uso.

6. ✅ **Preparación en segundo plano** (M8). Con `background: true`, `POST /exports` responde 202 con el
   `export_id`, y `GET /exports/{id}` dice `building` (con `done` y `total`), `ready` (con la respuesta
   completa) o `failed`. El avance vive en memoria: si el pod se reinicia responde 404 y la app repite
   la petición. Sin ese campo nada cambia, y la CLI sigue igual.

### 10.5 Algoritmo de planificación (*plan*)

Entradas: el manifest (`M`) y el listado del USB (`U`: ruta → tamaño, obtenido con SAF).

```
para cada entrada e en M:
    u = U[e.usb_path]
    si e.source == raw:
        si u existe y u.size == e.size:
            si verificación profunda: SKIP si xxh3(primer MiB de u + size) == e.hash, si no REWRITE
            si no:                    SKIP        # el nombre ya es el hash
        si no: ADD (u no existe) | REWRITE (tamaño distinto)
    si e.source == staging:
        si u existe y u.size == e.size y e.hash != null y hash(u) == e.hash: SKIP
        si no: ADD | REWRITE
huérfanos = (U ∩ {Contents/*, PIONEER/USBANLZ/**}) − rutas(M)
```

- Hashear los ficheros `Staging` existentes cuesta leerlos (una exportación de 1000 pistas tiene
  ~3000 ficheros ANLZ de pocos cientos de KB). Se paraleliza con 4 lectores y, si tarda
  demasiado, se puede desactivar ("reescribir siempre los ficheros de análisis"). Como los ids
  se conservan (§10.2.1), los ANLZ de las pistas que ya estaban coinciden y se saltan.
- `state.json` permite **saltarse el hashing**: si el tamaño y el hash del manifest coinciden con
  los registrados en `state.json` para esa ruta, y el `mtime` del fichero es **el mismo** que se anotó al
  escribirlo (`files[].modified`), se considera igual sin leerlo. No basta con que no sea posterior a
  `exported_at`: el reloj de un reproductor puede ir mal.

**Salida (el plan)** que ve el usuario **antes de confirmar**:

| Grupo | Contenido |
|-------|-----------|
| Playlists | Cada playlist con su acción (nueva / actualizada +5 −1 / sin cambios / se quita) |
| Ya en el USB | N pistas (X GB), agrupadas por playlist, con títulos |
| Se añadirán | M pistas nuevas (Y GB), con títulos y la playlist a la que pertenecen |
| Se actualizarán | Base de datos de rekordbox y análisis (Z MB) |
| No se incluyen | Pistas sin analizar o que ya no están en la biblioteca (`skipped`), con el motivo |
| Huérfanos (opcional) | K pistas que han dejado de estar en alguna playlist del USB por un "Quitar" o un "Actualizar" (W GB). Casilla "Eliminar", desmarcada por defecto |
| Espacio | Libre ahora / necesario / libre al terminar. Error bloqueante si no cabe |

El espacio libre se mide con `fstatvfs` sobre un fichero de prueba. `Root.COLUMN_AVAILABLE_BYTES` no
sirve: Android no deja que una app consulte las raíces del proveedor.

### 10.6 Escritura con SAF

**Acceso:**

- `ACTION_OPEN_DOCUMENT_TREE` sobre la **raíz** del USB, con `takePersistableUriPermission`. La
  app recuerda el árbol por `Root.COLUMN_UUID` y no vuelve a pedirlo al reconectar el mismo USB.
- Detección de conexión y desconexión: `StorageManager.registerStorageVolumeCallback` (API 30+),
  o el broadcast `ACTION_MEDIA_MOUNTED`/`UNMOUNTED` en API 26–29.

**Listado eficiente:**

- `Contents/` es plano: **una sola query** a `buildChildDocumentsUriUsingTree` con las columnas
  `DOCUMENT_ID`, `DISPLAY_NAME`, `SIZE`, `LAST_MODIFIED` y `MIME_TYPE`.
- `PIONEER/USBANLZ/` es un árbol de dos niveles: una query por directorio, en paralelo (4
  concurrentes). Se cachea `ruta relativa → documentId` para no resolver dos veces.

**Escritura segura por fichero** (SAF no tiene `rename` atómico garantizado):

1. Crear `{nombre}.bvault-tmp` en el directorio destino (`DocumentsContract.createDocument`).
2. `openFileDescriptor(uri, "w")` → `FileOutputStream` con buffer de 1 MiB. Mientras se escribe
   se calcula el hash (raw: xxh3 de la muestra; staging: xxh3 del fichero completo).
3. `fd.sync()` y cerrar.
4. Hash correcto → borrar el destino viejo si existe → `DocumentsContract.renameDocument(tmp,
   nombre)`. Si el proveedor no soporta `rename` (falta `FLAG_SUPPORTS_RENAME`): borrar el viejo
   y escribir directamente con el nombre final. El hash ya está verificado en memoria, así que
   solo se pierde la atomicidad.
5. Hash incorrecto → borrar el tmp y reintentar el fichero (máximo 3 veces).

**Orden de escritura** (para que un USB a medio escribir nunca quede incoherente para el CDJ):

1. Audio (`Contents/`) — lo más pesado; un corte aquí deja el USB con el PDB *viejo* intacto, que
   sigue siendo válido.
2. ANLZ. Como los ids se conservan, las pistas nuevas van a rutas ANLZ **nuevas**: no se
   sobrescribe ningún fichero que el PDB viejo esté usando.
3. `exportLibrary.db`, `DeviceLibBackup`, `DEVSETTING.DAT` y `djprofile.nxs`.
4. `BVAULT/state.json.pending`.
5. **`export.pdb`, el último**: es el "commit". Hasta este punto, el CDJ ve el estado anterior,
   completo y coherente.
6. `state.json.pending` → `state.json`. Si la app encuentra un `.pending` al reanudar, compara su
   hash del PDB con el PDB del USB para saber si el commit llegó a hacerse.
7. Huérfanos (si se pidió).
8. `DELETE /exports/{id}`, **solo si todo terminó bien**.

**Rendimiento:** la escritura es secuencial (un fichero a la vez; los pendrives no ganan con
escrituras paralelas). Los ficheros generados, que son pequeños, se descargan 4 por delante; el audio va
en directo de la red al USB.

**FAT32:** el límite de 4 GiB por fichero no afecta (2 GB es el máximo de subida). Los nombres
`{hash}.{ext}` son ASCII de 8.3+ y válidos en FAT32 y exFAT.

### 10.7 Ejecución en segundo plano y reanudación

- La transferencia corre en un `CoroutineWorker` (WorkManager) con `setForeground()`, tipo
  `dataSync` y una notificación con el progreso en bytes y botón de cancelar. En Android 15,
  `dataSync` tiene un límite de 6 h cada 24 h, más que suficiente.
- **Wake lock** de WorkManager. No se usa `WifiLock`: si en un móvil la copia va lenta con la pantalla
  apagada, es lo primero que hay que probar.
- La reanudación **no necesita estado propio**, porque el diff es idempotente:
  1. Room guarda `{export_id, tree_uri, cuerpo del POST /exports}` del export en curso (el
     contenido fusionado del §10.3.1, no solo ids de playlist).
  2. Al reanudar: `GET /exports/{id}/manifest`. Si da `404` (barrido o perdido), se vuelve a
     hacer `POST /exports` con el mismo cuerpo.
  3. Se vuelve a planificar contra el USB: lo ya escrito se salta y los `.bvault-tmp` huérfanos
     se borran.
- **USB desconectado o red perdida:** el worker espera 10 minutos a que vuelvan y sigue solo. Después
  queda en pausa, con "Continuar".
- **Al expulsar el USB con la copia en marcha, Android cierra la app**: lo hace con cualquiera que tenga un
  fichero abierto en él. Comprobado en el emulador: WorkManager la vuelve a lanzar a los pocos segundos,
  la notificación pide el USB y, al conectarlo, la copia sigue donde estaba.

### 10.8 Pantalla de exportación (flujo)

1. Conectar el USB → la app lo detecta (o lo pide la primera vez) y lee `state.json` (o usa
   `/exports/inspect`).
2. "Este USB" — playlists que contiene, cada una con su estado respecto al servidor ("al día",
   "+5 −1 en el servidor", "ya no existe en el servidor"), pistas y espacio libre.
3. Acciones: **Añadir playlists**; por cada playlist del USB, **Actualizar** / **Mantener** (por
   defecto) / **Quitar**; atajo "Actualizar todas".
4. `POST /exports` con el contenido fusionado → *spinner* "Preparando base de datos…" (síncrono,
   normalmente segundos).
5. Plan (§10.5) → el usuario revisa y confirma.
6. Transferencia con progreso por bytes, fichero actual y velocidad/ETA.
7. Resultado: "Listo para el CDJ", con un resumen. Si hubo errores, lista con "Reintentar
   fallidos".

---

## 11. Análisis

- Las subidas y las ingestiones ya encolan el análisis automáticamente. `POST /analyze`
  (re)lanza el análisis de las pistas no analizadas de unas playlists y devuelve un `batch_id`.
- `TrackView` gana `analysis_status: "analyzed" | "pending" | "running" | "failed"`:
  - `analyzed` si existe `analysis.json` (como hoy).
  - Si no, el estado del último job `analysis` con `dedup_key = hash` (`dead` → `failed`).
  - Un job `failed` se va a reintentar, así que se muestra como `pending`. Sin job, también.
  - Se calcula con una segunda consulta para toda la página (`Queue::latest_statuses`), sin N+1 y
    sin que `bvault-meta` tenga que conocer la tabla `jobs`.
- La UI marca las pistas no analizadas, que **no se exportan** (el export-builder las filtra hoy
  en silencio). El plan de exportación (§10.5) debe avisarlo: "3 pistas de 'Techno Peak' aún no
  están analizadas y no se incluirán".
- Reintento manual de fallidas: `POST /analyze` con las playlists. Fase 2: un
  `POST /tracks/{hash}/analyze` para reintentar una pista concreta.

### 11.2 Calidad real del sonido

Lo que enseña Spek, sin la imagen, y juzgado solo por el sonido: da igual de dónde venga el archivo. Cada
códec con pérdida corta los agudos a una altura que depende del bitrate (LAME: 128 kbps a 17 kHz, 192 a 18,8,
320 a 20,3), y volver a codificar a más bitrate no los devuelve: un 320 hecho de un 128 sigue cortado a
17 kHz. Las trampas, las alturas medidas y las fuentes están en `audio-quality-research.md`.

- **Una escala que el DJ ya conoce**, sin adjetivos: a qué *suena* el tema, en los mismos términos que se
  compra la música. «Suena a FLAC», «Suena a 320», «Suena a 128». Si el archivo dice más de lo que tiene:
  «FLAC, pero suena a 128». Por debajo de 320 lleva «⚠ no llega a 320»: el listón de un club.
- **Medida**, en la misma pasada que el BPM y la onda: el espectro medio de los bloques con sonido (FFT de
  4096, bandas de 100 Hz) y el escalón más alto entre 10 kHz y el final: 12 dB o más por debajo de las tres
  bandas anteriores en todo lo que queda a partir de 500 Hz más arriba, y de pie sobre música (por encima
  de -105 dB), no sobre el ruido de fondo. 12 dB y no más porque encima del corte no queda silencio: en un
  tema brillante, LAME deja un suelo plano solo 15 dB por debajo.
- **`quality` en `analysis.json` y en `/tracks`** (`bvault_core::Quality`):
  - `claims`: lo que dice el archivo. FLAC, WAV y AIFF son sin pérdida (contenedores distintos para lo
    mismo); los demás, su códec y el bitrate habitual más cercano a su media.
  - `sounds_like`: el bitrate de MP3 cuyo corte coincide, o sin pérdida si no hay corte. Nunca mejor que
    `claims`, y un escalón por debajo no cuenta (las medias de VBR y los codificadores varían eso). Sin
    saber si el tema dura menos de 10 s con sonido, o no tiene corte y sus agudos (19–20,5 kHz) quedan por
    debajo de -85 dB: en un tema oscuro un corte se hundiría en el ruido.
  - `reaches_320`: al menos como un MP3 de 320. AAC y Opus valen algo más por kbps (×1,25): un AAC 256 llega.
  - `real_sample_rate`: en un archivo de más de 48 kHz, 44,1 o 48 si no tiene nada por encima de 24,5 kHz
    (40 dB por debajo de la música): un CD hecho pasar por alta resolución.
  - `real_bits`: los bits usados, si son menos que los del archivo (16 rellenados a 24).
  - `fake_stereo`: los dos canales iguales.
  - `clipped`: tramos de tres muestras o más planos a 0 dB. Solo en sin pérdida: los decodificadores con
    pérdida se pasan de 0 dB y aplanan solos. Es cosa del master, no de la copia.
- **Opus convertido** (revisión 5): Opus corta siempre en seco en 20,0 kHz, sea cual sea su bitrate; un MP3 320
  de LAME a 48 kHz llega a 20,4. En un archivo a 48 kHz (el muestreo de Opus, y el que deja una conversión con
  ffmpeg), agudos 15 dB más débiles justo encima de 20 kHz (20,15–20,35) que justo debajo (19,5–19,9) son
  Opus: `sounds_like` es `opus` y la app dice «Suena peor que 320», o «FLAC, pero suena peor que 320». Su
  bitrate no se puede saber: probado con Opus de 64 a 256 kbps convertidos, todos cortan igual, y las demás
  huellas dependen más de la canción que del bitrate. Calibrado (2026-12-16): 19 de 20 Opus de 64 a 256 kbps
  convertidos a 320 a 48 kHz (falla uno de 64), ningún 320 ni FLAC auténtico; en las 173 canciones del PC
  marca una, un MP3 320 a 48 kHz hecho con ffmpeg.
- **Límites**: a 44,1 kHz el corte de Opus y el de un MP3 320 de LAME coinciden, así que un Opus convertido a
  44,1 suena a 320 y no se delata. Un AAC de 128 bien hecho llega a 20 kHz y tampoco. Tampoco un MP3 V0 o un AAC 256 convertidos (no cortan por debajo de 21 kHz); harían
  falta otros métodos (la rejilla de MDCT de Derrien), fuera de este hito. Un 96 kHz de grabación real
  filtrada a 24 kHz se confunde con un CD.
- **Calibrado** (2026-12-15) con 6 FLAC locales y sus falsificaciones hechas con ffmpeg: 6 de 6 MP3 320
  hechos de un 128, 6 de 6 desde AAC 128 y 6 de 6 FLAC desde un 128 suenan a 128 (o a 112, un tema oscuro);
  desde un 192, 4 de 6 (los otros 2, temas oscuros, sin saber); ningún original rebajado. Un FLAC de 44,1
  subido a 96 kHz, uno de 16 bits rellenado a 24 y uno mono duplicado: los tres se ven. En 173 canciones
  reales del PC rebaja 18: 320 cortados a 15,3–17 kHz, MP3 de 224 que suenan a 128 o 192, conversiones de
  ffmpeg y cuatro FLAC que no lo son. Revisados a mano en el espectro: todos con el escalón claro.
- Los análisis anteriores no lo tienen: la revisión 4 del análisis rehace cada tema cuando se vuelve a pedir
  (importar su playlist), no todos a la vez.
- **App**: la frase en la fila de la biblioteca, en lugar del formato y el bitrate, roja si no llega a 320.
  Al tocarla, una tarjeta con lo medido: a qué suena y qué dice el archivo, hasta dónde llegan los agudos
  (con la referencia: un 128 a 17 kHz, un 320 a 20,5, un FLAC hasta el final), el muestreo, los bits, si es
  estéreo de verdad y los recortes del master.

### 11.1 Cue points y beatgrid editables

**Hecho el 2026-12-14** (M19 y M20).

Comprobado el 2026-12-12 sobre el código y la
[descripción pública del formato](https://djl-analysis.deepsymmetry.org/rekordbox-export-analysis/anlz.html).
**Es viable**: el formato lo admite, el modelo (`TrackAnalysis.cue_points`, `beat_grid`) ya existe y el
export se genera entero en el servidor. Hitos M19–M21.

| Pieza | Cómo queda |
|-------|------------|
| Beatgrid en el USB (`PQTZ`) | Parte de la rejilla del usuario, si la hay |
| Cue points en el USB (`PCOB`, `PCO2`) | Reescritos, con una exportación de rekordbox como referencia |
| `exportLibrary.db` (Device Library Plus) | **Su tabla `cue` se deja vacía: rekordbox también la deja así** |
| Guardar cambios | Tabla `track_marks` y sus endpoints |
| Onda ampliada en la app | `GET /tracks/{hash}/waveform/detail`: 150 columnas por segundo, dos bytes cada una |

**Las marcas no van en el análisis.** El análisis es inmutable y lo comparten todos los usuarios que
tienen la misma canción. Las marcas se guardan aparte, por usuario y pista, y se aplican encima:

```
track_marks(user_id, hash, version, marks jsonb)   # marks = {grid, cues}
grid = {bpm, downbeat_ms}                 # null = la del análisis
cue  = {slot: 1–8, time_ms, color, name}  # hot cues A–H; color = código de rekordbox, 0 = ninguno
```

- `GET /tracks/{hash}/marks` devuelve las marcas con su `version`; `PUT` las sustituye enteras y exige la
  versión leída (409 si ya no es la última), para que dos móviles no se pisen. La app mezcla entonces ambos
  cambios, cue a cue. Volver a analizar una canción no las toca.
- Los tiempos son los de rekordbox. `player_lag_ms` es lo que hay que sumar a la posición del reproductor.
- La posición no es la que dice el reproductor, que cada pocos segundos se corrige de golpe. `PlaybackClock` avanza al
  ritmo de la música, se acerca poco a poco a lo que él dice y solo salta cuando avisa de un salto o una pausa.
- Al pausar, el reproductor vuelve a la posición que se mostraba, para que la línea no se mueva luego.
- Tras un salto, el sonido empieza en cuanto hay 20 ms descodificados, y con la vista ampliada abierta el reproductor usa la
  salida de baja latencia (`QuickStart`). Medido en el emulador: leer el fichero no influye; el resto es descodificar y
  abrir la salida.
- Al arrastrar la onda no suena el reproductor, que no sabe ir hacia atrás ni a la velocidad del dedo. La app pausa la
  música, decodifica aparte el trozo bajo la aguja (`TrackPcm`) y lo reproduce siguiendo al dedo (`Platter`,
  `Scrubber`). Si algo de eso falla, se arrastra sin sonido y lo demás funciona.
- En el móvil, un fichero por pista en `files/marks`, y no Room, porque esa base es una caché que se rehace.
- `build_export` aplica las marcas justo después de leer `analysis.json`. Así el BPM corregido llega a los
  ANLZ, a `export.pdb` y a `exportLibrary.db`, y los tres coinciden.
- En el USB solo cambian los ANLZ de esa pista y las bases de datos. El audio no se vuelve a copiar.
- Las marcas son de la pista, no de la playlist: al sincronizar van siempre las últimas, también en las
  playlists que se mantienen.
- **El `.DAT` lleva los hot cues A–C y el `.EXT`, los D–H (`PCOB`) y los ocho con color y nombre (`PCO2`)**, así
  que un CDJ-2000, que tiene tres botones, verá solo los tres primeros.

**Cue points puestos en el CDJ.** El reproductor los guarda en los ANLZ del USB (por
confirmar en uno real), y una exportación los pisaría. Por eso M8 compara cada ANLZ con el hash de `state.json` antes de
reescribirlo y avisa; M21 los trae al servidor. La fecha del fichero no sirve como señal, porque no hay
garantía de que el reloj del reproductor esté en hora.

**"Tal cual en rekordbox"** son dos cosas. Abrir el USB en rekordbox debe mostrar las marcas (M19 lo
comprueba). Llevarlas a la colección del PC es otro camino: un `rekordbox.xml`, que `bvault-core/src/xml.rs`
ya sabe generar con cue points y tempo pero que ningún servicio ofrece (§17, A9).

---

## 12. Ingestión: YouTube, cookies y Google Drive

### 12.1 Buscar y descargar

- `GET /search?q=&limit=` (ya existe) → resultados con miniatura (`thumbnail`, que la spec ya
  prevé "para Android"). Se cargan con Coil.
- `thumbnail` llega siempre vacío: la búsqueda rápida de yt-dlp no lo rellena. La app deduce la
  imagen del `video_id` (`i.ytimg.com`) y la pide con un cliente HTTP propio, sin el token.
- `POST /ingest/ytdlp {url, title, playlist_ids}` encola; `GET /ingest/ytdlp` devuelve las
  descargas del usuario, cada una con su pista y el estado del análisis cuando termina. Hasta M10
  se consulta cada 3 s mientras haya algo en marcha y la pantalla esté visible.
- La app pide siempre `https://www.youtube.com/watch?v=<id>`, la misma forma que usa la CLI con las
  playlists. El servidor reconoce las descargas repetidas por la URL exacta.
- Para una playlist de YouTube, la app pide la lista al servidor (§12.2), descuenta las ya
  completadas (`GET /ingest/ytdlp/completed`) y encola el resto. Es la misma lógica que la CLI.
- Playlist de destino: se guarda con el trabajo (`job_playlists`) y la aplica el gateway cuando
  `yt-dlp-ingest` informa del éxito. Así no depende de que la app siga abierta.

### 12.2 Playlists de YouTube con el permiso de Google

**Decisión (2026-12-13):** la app pide el mismo permiso que la CLI, `youtube.readonly`, y con su mismo
registro en Google. Sustituye a la decisión anterior, leerlas con las cookies, que con una cuenta real no
llegó a conectar.

- La página de Google se abre en el navegador del móvil (Custom Tabs; Google no admite un WebView). La
  respuesta llega a un puerto de `127.0.0.1` que la app abre mientras espera, con `state` y PKCE.
- **La app vuelve delante antes de cambiar la respuesta por el permiso.** Desde Android 15, una app que
  lleva unos segundos detrás de otra se queda sin red: las peticiones fallan como si no hubiera Internet.
  Comprobado en Android 16: a los 17 s detrás, `unknown host`; 1 s después de volver, funciona.
- Los fallos de Google tienen sus propios errores (`GoogleUnreachable`, `Google`), con la causa técnica. Nunca
  se muestran como fallos del servidor de BeatVault.
- El permiso se guarda cifrado en el móvil y no pasa por el servidor. Se borra al desconectar, que también
  lo retira en Google, y al cerrar la sesión de BeatVault.
- La app lee las playlists con la API de YouTube y pide las descargas al servidor, como siempre. Si la API
  no conoce una playlist (los *mixes*) o no hay permiso, la lee el servidor.
- **Claves**: `core/build.gradle.kts` las toma de los ficheros de la CLI, que no están en el repositorio.
  Sin ellos la app compila, pero no puede conectar. Quedan dentro de la APK, así que **una APK hecha con
  ellas no debe publicarse**; hay que resolverlo antes de M13, por ejemplo con un cliente de tipo Android.
- **Límite**: `youtube.readonly` es un *scope* sensible. Si el proyecto de Google está en modo *testing*,
  solo entran los usuarios de prueba y el permiso caduca a los 7 días; la app lo detecta y lo vuelve a pedir.

El servidor sigue pudiendo leerlas con yt-dlp:

- `GET /ytdlp/playlist?url=` → yt-dlp con `extract_flat` y las cookies del usuario →
  `[{title, url, duration_secs, thumbnail, video_id}]`. Funciona con playlists públicas, ocultas
  y **privadas**.
- `GET /ytdlp/my-playlists` → yt-dlp sobre `https://www.youtube.com/feed/playlists` con cookies
  → la lista de playlists del usuario.

Ambos se implementan en el servicio Python (como `/search`) y el gateway los expone con la
misma autenticación interna.

### 12.3 Cookies de YouTube (absorbe BeatVault Connect)

Problemas de la implementación actual y cómo se resuelven:

| Problema | Solución |
|----------|----------|
| Google bloquea a menudo el login en WebView ("este navegador no es seguro"). El truco de quitar `; wv` del User-Agent es frágil. | El WebView se retiró el 2026-12-13. Queda **importar un `cookies.txt`** con el selector de ficheros (exportado desde un navegador de escritorio). La app valida el formato antes de subirlo. Solo hace falta si YouTube bloquea las descargas o un vídeo es privado. |
| `CookieManager.getCookie()` solo da `nombre=valor`, sin dominio, expiración ni *host-only*. | Se mantiene la conversión a Netscape con estas correcciones: todas con `secure=TRUE` (YouTube es solo HTTPS); las `__Host-*` como *host-only* (`www.youtube.com`, `includeSubdomains=FALSE`); se leen tanto `https://www.youtube.com` como `https://youtube.com`. |
| **El navegador sigue usando la sesión después de exportarla**, y Google rota las cookies (`__Secure-1PSIDTS`). La copia del servidor queda invalidada en horas o días. | Es la recomendación oficial de yt-dlp: **tras sincronizar, la app borra las cookies del WebView** (`CookieManager.removeAllCookies` y `WebStorage.deleteAllData`). La sesión "vive" solo en el servidor, y yt-dlp-ingest ya devuelve las cookies refrescadas tras cada descarga. |
| La app guarda la contraseña de BeatVault en claro. | Usa la sesión de la app (§5). |
| No se sabe cuándo han caducado. | `GET /auth/youtube/status` → `{status: "ok" \| "expired" \| "missing", checked_at}`. El servicio Python marca `expired` cuando yt-dlp falla con "Sign in to confirm you're not a bot" o un error de login, y se emite el evento WS `youtube.cookies`. La app muestra un aviso con "Volver a conectar YouTube". |

### 12.4 Google Drive

La CLI importa una carpeta de Drive desde el servidor (OAuth `drive.readonly`, un *scope*
**restringido** que exige una auditoría de seguridad de Google para salir de *testing*).

**Decisión para Android:** usar el **selector de ficheros del sistema**. Google Drive es un
`DocumentsProvider`: el usuario elige ficheros de Drive con `ACTION_OPEN_DOCUMENT`
(multi-selección) y la app los sube con el flujo del §8. No hay OAuth ni cliente de Google.

- **Hecho (2026-12-13)**, con `ACTION_GET_CONTENT` en lugar de `OPEN_DOCUMENT`: dirigido a la app de Drive, abre
  directamente sus archivos. Si Drive no está instalada, se abre el selector del sistema. Límites: M11.
- Pega: el móvil descarga y vuelve a subir (doble tráfico). Para importar carpetas grandes
  sigue estando `bvault ingest gdrive` en la CLI.
- Las carpetas de Drive no se pueden elegir con `OPEN_DOCUMENT_TREE`, porque el proveedor de
  Drive no lo soporta. Se eligen ficheros (con "Seleccionar todo" dentro de la carpeta).

### 12.5 Soulseek

```
app → gateway → cola (Postgres) → soulseek-ingest → slskd → red Soulseek
                                        ├→ LiteLLM → DeepSeek
                                        ├→ yt-dlp-ingest (/search, para averiguar nombres)
                                        └→ gateway (sube el archivo, como las demás fuentes)
```

**API** (contrato en `bvault-app/api/openapi.yaml`):

| Ruta | Qué hace |
|---|---|
| `POST /soulseek/searches {prompt, mode}` | Empieza una búsqueda. `mode`: `ai` o `words` |
| `GET /soulseek/searches` | Las recientes del usuario |
| `GET /soulseek/searches/{id}` | Pasos, respuesta, candidatos y el estado de cada descarga |
| `POST /soulseek/searches/{id}/downloads {track_ids, playlist_ids}` | Descarga los elegidos |
| `GET /downloads`, `POST /downloads/{id}/retry` | Descargas de todas las fuentes |

- Con `SOULSEEK_ENABLED` sin activar, el gateway responde 503 con un mensaje, y la app dice que el servidor
  aún no lo tiene.
- La app consulta cada segundo mientras se busca y cada 3 s mientras se descarga, hasta que haya tiempo real (M10).
- **Límites por búsqueda**: 8 turnos del modelo, 12 búsquedas y 150 s. slskd: 30 búsquedas cada 220 s, porque el
  servidor de Soulseek expulsa a quien hace más.
- **Descarga**: hasta 60 s en la cola de un usuario, y se prueba con los demás sin dejar el puesto en la mejor. Si
  nadie más la envía, se esperan 45 min en ella. 16 a la vez, casi todas esperando; se decodifican de dos en dos.
- **Un solo pod** (`Recreate`): una cuenta admite una sola sesión, y otra echaría a la primera.
- **Seguridad**: la API de slskd escucha solo dentro del pod. Las claves están en SSM
  (`/lab/compute/{soulseek_username,soulseek_password,slskd_api_key,litellm_api_key}`). El rol `lab-k8s-workload`
  enumera los parámetros que puede leer: uno nuevo hay que añadirlo también a su política, en AWS. Al modelo le llegan la
  petición y nombres de archivo, nunca quién la hace.
- **Desarrollo**: `python dev/local_stack.py --soulseek` levanta una red simulada, sin cuenta; `--soulseek real` usa
  la de verdad. Con las variables `LLM_*` usa la IA; sin ellas, solo se busca por palabras. **La simulada no basta**
  para dar por bueno un cambio en la búsqueda.

### 12.6 Spotify

Servirá como origen de listas, no de audio. Está planteado en los hitos
[M17 y M18](milestones.md#m17--spotify-investigación).

### 12.7 SoundCloud

Construido el 2026-12-29: [hito M25](milestones.md#m25--soundcloud-tu-cuenta-tus-me-gusta-y-su-buscador) e
[investigación §9](soundcloud-research.md#9-con-cuenta-medido-el-2026-12-29). Siempre con la cuenta del usuario.

- **Sesión**: solo la cookie `oauth_token`. La app la toma de una ventana integrada (`WebView`) con la página de
  SoundCloud (correo o Google), en cuanto aparece en `m.soundcloud.com`. Necesita `setSupportMultipleWindows` y
  `onCreateWindow`: Google se abre en otra ventana. Después borra las cookies de esa ventana y la envía al gateway
  (`PUT /auth/soundcloud`, solo con sesión de usuario), que la guarda cifrada como las cookies de YouTube
  (`bvault_auth::encrypt_cookie`, migración 0019). Solo `yt-dlp-ingest` la lee, con la clave interna. Probado con
  Google en el emulador el 2026-12-29: sin bloqueo, y el token dura un año. App: `ui/soundcloud/SoundCloudSignIn.kt`.
- **Lectura**: `yt-dlp-ingest` (`soundcloud.py`) usa el cliente de SoundCloud de yt-dlp (`_call_api`, interno) para
  las listas, con un `YoutubeDL` por usuario y un diccionario de cabeceras propio en cada extractor (el de yt-dlp es
  de clase y mezclaría cuentas). Clasifica cada pista con su JSON: `policy` `BLOCK` (país) o `SNIP` (Go+);
  `media.transcodings` todos `ctr-`/`cbc-` (DRM); `downloadable` y `has_downloads_left` (original); `preset` del mejor
  no cifrado (AAC 160, AAC 96, MP3 128). `purchase_url`: descarga en otra web.
- **Descarga**: `username=oauth`, `format=download[ext~='^(mp3|wav|aiff|aif|flac|m4a|aac)$']/bestaudio[format_id!=download][format_id!*=preview]`,
  sin `FFmpegExtractAudio`. Se comprueba que la sesión valió (`_HEADERS` con `Authorization`) antes de bajar nada; si
  no, `POST /internal/soundcloud/expired` y el gateway responde 428 a la app desde entonces. DRM, Go+ y bloqueadas
  fallan sin intentarlo, como fallos definitivos.
- **Límite**: como mucho un enlace de original cada 7,5 s por cuenta. El turno se reserva en Postgres
  (`users.soundcloud_next_original`, `POST /internal/soundcloud/original-turn`), común a todos los pods; un 429 que
  llegue igual lo reintenta yt-dlp (`extractor_retries` 3, a 20 s).

### 12.8 Bandcamp, Beatport y TIDAL

Investigados, sin construir: [investigación](other-sources-research.md). Bandcamp y Beatport solo dan archivos de lo comprado;
TIDAL, como Spotify, solo serviría para leer listas.

---

## 13. Arquitectura de la app

### 13.1 Stack

| Área | Elección | Notas |
|------|----------|-------|
| Lenguaje | Kotlin 2.x, JDK 17 | — |
| SDK | `minSdk 26`, `targetSdk 35`, `compileSdk 36` | minSdk 26 cubre >97 % de dispositivos y permite `java.time` y foreground services modernos |
| UI | Jetpack Compose + Material 3 | Capa de tema propia (ver el plan de diseño) |
| Navegación | Navigation Compose (rutas tipadas) | — |
| DI | Hilt | — |
| Red | OkHttp 4 + Retrofit + `kotlinx.serialization` | Un `OkHttpClient` compartido (pool de conexiones, TLS y auth) |
| Tiempo real | WebSocket de OkHttp | §7 |
| Persistencia | Room (caché y estado de trabajos) + DataStore (ajustes y token cifrado) | — |
| Cifrado | Tink + Android Keystore | §5.4 |
| Trabajo en segundo plano | WorkManager (`CoroutineWorker`, `setForeground`) | Subidas, descargas y export |
| Audio | Media3 (ExoPlayer, Session, OkHttp datasource, `SimpleCache`) | §9 |
| Imágenes | Coil 3 | Miniaturas de YouTube |
| Hash | xxh3-64 (`net.openhft:zero-allocation-hashing`, `LongHashFunction.xx3()`) | **Validar con vectores de `bvault-hash`** (§16) |
| Logs | Timber; exportación de logs desde Ajustes para depurar | Sin analítica ni crash reporting de terceros |

### 13.2 Módulos de Gradle

Para un único desarrollador, pocos módulos y bien cortados:

```
bvault-android/
├── app/      # UI (Compose), navegación, DI, servicios (Media3, WorkManager), escritor SAF
├── core/     # red, auth, sesión cifrada, modelos API, Room, repositorios, WebSocket (Android library)
└── engine/   # Kotlin puro (JVM): hash de contenido, state.json, fusión y planificador del export
```

`:engine` no depende de Android: la lógica que decide qué se escribe en el USB se prueba
entera con tests JVM, sin emulador. El escritor SAF (que sí necesita Android) implementa la
interfaz de verificación del planificador desde `:app`.

### 13.3 Capas y flujo de datos

- **UI** (Composables + `ViewModel` con `StateFlow<UiState>`), con flujo de datos unidireccional.
- **Repositorios** (`LibraryRepository`, `PlaylistRepository`, `IngestRepository`,
  `ExportRepository`, `PlaybackRepository`, `AuthRepository`): única fuente de verdad, Room
  como caché y la red como origen.
- **Estrategia de caché:** *stale-while-revalidate*. Las pantallas muestran Room al instante y
  refrescan en segundo plano. Se guarda la biblioteca entera, no solo la página visible: así la
  búsqueda y el orden por BPM son locales y funcionan sin conexión. La caché se vacía al cerrar
  sesión y al iniciarla. Los eventos WS actualizan Room directamente.
- **Errores:** un `sealed interface AppError` (`Network`, `Unauthorized`, `NotFound`,
  `Server(msg)`, `Usb(…)`) mapeado a mensajes en español en un solo sitio.

### 13.4 Inventario de pantallas (funcional)

El diseño visual va aparte; este es el inventario funcional del que parte ese plan.

1. **Bienvenida / servidor:** URL (precargada con `https://192.168.0.200.nip.io`), prueba de
   conexión (`/health`) y diagnóstico ("¿Tailscale está activo?").
2. **Login.**
3. **Biblioteca:** lista paginada, búsqueda, orden (fecha, título, BPM), filtro "sin analizar",
   selección múltiple → añadir a playlist / descargar.
4. **Playlists:** lista, detalle (pistas, duración total, estado de análisis), crear, renombrar,
   borrar, "Analizar", "Exportar", "Descargar".
5. **Añadir:** una tarjeta por fuente: YouTube, Soulseek, Google Drive y Este móvil.
6. **Descargas:** las que están en marcha y todas las pasadas, de cualquier fuente, ordenadas por día, fuente,
   peso o estado (sin completar, sin analizar, analizadas). Encima, las subidas desde el móvil, que solo se
   recuerdan mientras la app sigue abierta.
7. **Reproductor:** mini-player persistente y pantalla completa.
8. **USB / Exportar:** flujo del §10.8.
9. **Ajustes:** servidor, cuenta, sesiones abiertas, conexión de YouTube, caché de streaming,
   "solo Wi-Fi", ubicación de las descargas, actualizaciones, exportar logs, acerca de.

### 13.5 Lo que está en marcha

`DownloadMonitor` (`:core`) es el único que sabe cómo van descargas y subidas. La pantalla y la notificación le
preguntan a él, y una misma respuesta del servidor sirve a las dos. Cuenta por tandas: desde que empieza la primera
hasta que han acabado todas. Guarda en un archivo los ids de la tanda, para poder decir cómo acabó aunque
Android haya cerrado la app.

`TransfersWorker` mantiene la notificación en primer plano (`dataSync`, el mismo tipo que el export) y la suelta si
nada cambia en 10 min; desde entonces hace una consulta suelta cada 15 min como mínimo. Arranca
siempre con la app a la vista, porque Android no lo permite de otra forma. `BvFloating` ocupa el
hueco del botón flotante de cada pantalla y `belowFloating` da a las listas el margen que necesitan debajo.
Cuando M10 traiga el WebSocket, sus eventos sustituirán a las consultas de `DownloadMonitor`.

### 13.6 Permisos (manifest)

`INTERNET`, `ACCESS_NETWORK_STATE`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`,
`FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `POST_NOTIFICATIONS` (Android 13+, pedido en contexto),
`WAKE_LOCK`, `REQUEST_INSTALL_PACKAGES` (actualizador, §15). **No** hacen falta permisos de
almacenamiento: SAF y MediaStore cubren todo.

---

## 14. Seguridad

| Tema | Medida |
|------|--------|
| Transporte | Solo TLS (§4); sin cleartext; HSTS en el ingress |
| Credenciales en el móvil | Solo el token, cifrado con Tink y el Keystore; nunca la contraseña |
| Sesiones | Expiración deslizante + tope absoluto + revocación por dispositivo (§5) |
| Rutas internas expuestas | Hoy `/internal/*` es accesible por el ingress (regla `/`). Hay que **bloquearlo en el ingress** (un `Ingress` aparte con `nginx.ingress.kubernetes.io/server-snippet` que devuelva 404, o una regla de path explícita hacia un backend nulo). La suplantación con `X-Internal-Key` + `X-User-Id` solo debe ser posible dentro del clúster. |
| Cookies de YouTube | `GET /auth/youtube/cookies` solo con la clave interna; la app nunca las vuelve a leer |
| Acceso de terceros a la red | ACL de Tailscale por grupo: solo `tcp:443` a `.200` (§4.4) |
| APK | Firmado con una clave de release propia (§15); `isMinifyEnabled = true` (R8) |
| WebView | Solo para el login de Google; sin `addJavascriptInterface`; JavaScript activado solo ahí |
| Logs | Nunca se registran tokens, cookies ni URLs con secretos (un interceptor redacta `Authorization`) |

---

## 15. Distribución y actualizaciones

### 15.1 Repositorio y CI

- **Nuevo submódulo `bvault-android`**, coherente con `bvault-app`, `bvault-infra` y
  `bvault-manifests`. `bvault-android-connect/` se eliminó el 2026-12-29, con la sincronización
  de cookies ya en la app.
- GitHub Actions: `assembleRelease` + tests en cada PR. En los tags `v*`, APK firmado + `sha256`.
- Clave de firma: keystore en un secreto de GitHub (base64) y contraseña en otro secreto. **Copia
  de seguridad offline obligatoria**: si se pierde la clave, los usuarios tienen que desinstalar
  para actualizar y pierden las descargas privadas y la sesión.

### 15.2 Versionado

- `versionName` = SemVer (`1.4.2`).
- `versionCode` = `major*10000 + minor*100 + patch`.

### 15.3 Actualizador integrado

Sin Play Store, hace falta un mecanismo propio:

- Un fichero `latest.json` `{versionCode, versionName, url, sha256, notes, min_supported}` servido
  desde **el propio servidor**, mediante un pequeño Deployment de nginx estático en
  `bvault-prod` bajo `/app/android/`. Así no depende de terceros y los usuarios ya tienen acceso.
  El pipeline de release lo publica.
- La app lo consulta al arrancar (como mucho una vez al día) → aviso → descarga con
  `DownloadManager` → verifica el `sha256` → `PackageInstaller`.
- `min_supported`: permite forzar la actualización si cambia el contrato de la API.

### 15.4 Compatibilidad de API

- `GET /health` pasará a devolver `{"status": "ok", "api_version": N}`. La app declara el rango
  de `api_version` que soporta y avisa si el servidor es más antiguo ("actualiza el servidor").
- Los cambios del §6.2 son **aditivos**, así que la CLI actual sigue funcionando.

---

## 16. Testing

| Nivel | Qué | Cómo |
|-------|-----|------|
| Vectores de hash | El xxh3 de Kotlin coincide **exactamente** con `bvault-hash` | Un test en Rust genera `hash_vectors.json` (tamaños 0, 1, 1 MiB−1, 1 MiB, 1 MiB+1, 50 MiB; contenido pseudoaleatorio con semilla). El test JVM de Android los recalcula. **Bloqueante para la fase 1.** |
| Contrato | Las respuestas reales cumplen `openapi.yaml` | En el CI de `bvault-app`: un test de integración levanta el gateway con Postgres efímero y valida respuestas con un validador OpenAPI. En Android: los modelos `kotlinx.serialization` se prueban con ejemplos extraídos de la spec. |
| Fusión | Contenido final del USB (§10.3.1) | Tests JVM puros: añadir B con A en el USB (A se conserva), actualizar A (+/−), mantener A cambiada en el servidor, quitar A, pista borrada de la biblioteca, nombres duplicados, ids conservados y nuevos en `max+1` |
| Planificador | Diff y plan (§10.5) | Tests JVM puros: USB vacío, USB al día, añadir 1 pista, PDB del mismo tamaño y distinto hash (regresión §19.1), huérfanos, sin espacio |
| Generador con ids | `build_export` con ids explícitos y con huecos | Tests Rust: PDB válido (`validate_pdb`), rutas ANLZ estables; `inspect` de un PDB generado devuelve lo mismo que se le pasó (ida y vuelta) |
| Cue points y beatgrid | Lo que lee rekordbox y el CDJ (§11.1) | Tests Rust contra un export hecho con rekordbox, más comprobación manual en rekordbox y en el CDJ |
| Escritor SAF | Escritura, renombrado, cortes | Tests instrumentados con un `DocumentsProvider` falso (en el APK de test) que simula ausencia de rename, fallos de E/S y desconexión |
| Reanudación | Matar el proceso a mitad del export y relanzar | Test instrumentado + prueba manual |
| Extremo a extremo | Export real → rekordbox 5 y 6, y **CDJ real** cuando se pueda (§16.1) | Lista de comprobación manual por release: el USB monta, se ven las playlists, carga la forma de onda, beat grid correcto. También se verifica que `BVAULT/` no molesta al CDJ y que **un PDB con huecos en los ids de pista** (tras quitar pistas) carga bien. |
| Red | Remoto por Tailscale con datos móviles | Prueba manual: subida de 1,5 GB con cambios Wi-Fi → 4G y modo avión a mitad |

### 16.1 Reproductores de referencia

No hay ninguno disponible para probar. Los modelos a los que se apunta son el **CDJ-2000** y el
**XDJ-700**, muy habituales. Lo que eso implica:

- Mandan `export.pdb` y los ANLZ. Los ficheros nuevos (`exportLibrary.db`, `.2EX`) son para reproductores
  posteriores: se siguen escribiendo, pero un fallo ahí no afecta a estos dos.
- El [manual del CDJ-2000](https://docs.pioneerdj.com/Manuals/CDJ_2000_DRB1475_manual/?Page=4) lista MP3,
  AAC, WAV y AIFF. **FLAC no aparece**, así que el plan de exportación avisa de esas pistas. Lo que baja de
  YouTube es MP3. Del XDJ-700, su
  [manual](https://docs.pioneerdj.com/Manuals/XDJ_700_DRI1271A_manual/?Page=5) lista los mismos cuatro; el
  [anuncio de Pioneer](https://www.pioneerdj.com/en/news/2015/xdj-700/) añade ALAC y FLAC. Se avisa igual.
- El CDJ-2000 tiene tres botones de hot cue (A–C), que son los que lleva el `.DAT`. El
  [XDJ-700](https://www.pioneerdj.com/en/product/player/xdj-700/black/specifications/) también admite hot
  cues; falta confirmar cuántos.
- rekordbox lee el mismo USB, pero es más tolerante que un reproductor: que lo abra bien es necesario, no
  suficiente. Antes de usar BeatVault en un bolo hay que probar el USB en un reproductor de verdad.

---

## 17. Decisiones abiertas

Cada una tiene un valor por defecto. Si no se dice lo contrario, se aplica ese.

| # | Pregunta | Por defecto |
|---|----------|-------------|
| A1 | ¿Se puede crear una cuenta desde la app, o las crea el administrador? | **Solo el administrador** (la CLI `bvault register`, o un flag `ALLOW_REGISTRATION=false` en el gateway). Con el APK repartido a mano, el registro abierto expone el servidor a cualquiera de la tailnet. |
| A2 | ¿Las otras personas entran como miembros de la tailnet o por *node sharing*? | **Node sharing** del nodo subnet router, más el grant restringido del §4.4. |
| A3 | ¿Las playlists tienen orden? Hoy son un conjunto (`playlist_tracks` sin posición). | **Orden por fecha de añadido** en v1. Reordenar a mano (columna `position`) en la fase 4 si hace falta. |
| A4 | ¿El USB guarda también una copia de las pistas fuera del `Contents/` gestionado? | **No**: BeatVault es dueño de `Contents/` y `PIONEER/`. El resto del USB no se toca. |
| A5 | Tamaño de la caché de streaming por defecto | **1 GB** |
| A6 | ¿Descargas visibles en la galería de música (MediaStore) o privadas? | **MediaStore** (`Music/BeatVault`) |
| A7 | Idioma de la app | **Español** de base, con todos los textos en `strings.xml` (preparado para inglés) |
| A8 | ¿Conservar en el USB contenido que no es de BeatVault (un export de rekordbox, pistas de otra persona)? | **Sí, desde M24** (2026-12-16, a petición del usuario): sus filas del PDB se copian tal cual y sus ANLZ no se tocan; cualquier playlist se puede editar (§10.3.2). |
| A9 | ¿Ofrecer también un `rekordbox.xml` para llevar los cue points a la colección del PC? | **No de momento**: basta con el USB. Necesita además los audios en el PC. |

---

## 18. Plan de implementación por fases

Cada fase se puede usar por sí misma. Dentro de cada una, primero el backend y luego la app.
Lo marcado con ✅ está hecho; el detalle y las pruebas están en los [hitos](milestones.md).

### Fase 0 — Cimientos (backend e infraestructura)

- ✅ PKI: CA raíz offline, intermedia en SSM, cert-manager, `ClusterIssuer` y TLS en el ingress.
- `ssl-redirect`, cuando la CLI y Connect usen HTTPS.
- Bloquear `/internal/*` en el ingress. ACL de Tailscale con grupo (§4.4).
- ✅ Sesiones: expiración deslizante, `device_name`, `/auth/me` y `/auth/sessions` (migración 0013).
- ✅ `/health` con `api_version`.
- ✅ Vectores de hash (§16).
- ✅ Corregir `cpcu` en el Deployment del gateway (§19.4).

### Fase 1 — App: biblioteca, playlists y streaming

- ✅ Proyecto `bvault-android` (módulos, Hilt, red con la CA empaquetada, tema base).
- ✅ Servidor + login + almacenamiento cifrado del token.
- ✅ Biblioteca, playlists (+ `PATCH /playlists/{id}`, `GET /playlists/{id}/tracks`,
  `analysis_status`).
- ✅ `Range` en `/tracks/{hash}/raw` → reproductor Media3 con caché y forma de onda.
- Descarga local.

### Fase 2 — Exportación diferencial (el núcleo)

- ✅ Servidor: hash en `Staging`, `POST /exports` con contenido explícito e ids, generador con
  ids explícitos, `POST /exports/inspect` y TTL por inactividad.
- ✅ Servidor: `POST /tracks/lookup`.
- ✅ Motor en Kotlin (`:engine`): `state.json`, fusión (añadir / actualizar / mantener / quitar) y
  planificador.
- ✅ App: vista previa, escritor SAF, worker de foreground y reanudación (M8).
- ✅ App: actualizar y quitar por playlist, huérfanos y avisos de formato (M9).
- **Prueba en rekordbox** antes de cerrar la fase, incluidos los huecos en los ids. En un CDJ real,
  cuando se pueda (§16.1).
- Después: cue points y beatgrid editables (§11.1).

### Fase 3 — Ingestión y tiempo real

- WebSocket: trigger (0015), hub y `/ws`. Hook de progreso en yt-dlp.
- Subida reanudable (`/uploads`). Ajustes del ingress para `/ws` y `/uploads`.
- ✅ YouTube: búsqueda, URL, "Compartir" y lista de descargas.
- ✅ YouTube: `/ytdlp/playlist`, `/ytdlp/my-playlists`, descarga por lotes.
- ✅ Cookies: WebView mejorado, importar `cookies.txt`, borrar tras sincronizar y
  `/auth/youtube/status`. ✅ `bvault-android-connect` retirada (2026-12-29).
- Pantalla de actividad.

### Fase 4 — Distribución y pulido

- CI de release firmado, `latest.json` y actualizador integrado.
- Diseño visual definitivo (ver el plan aparte).
- Progreso por fase del analysis-worker, forma de onda en el reproductor y orden manual de
  playlists (si A3 lo pide).

---

## 19. Hallazgos colaterales en el código actual

Encontrados al preparar este documento. No dependen de la app Android, pero conviene
arreglarlos.

1. ✅ **La CLI de escritorio podía dejar el PDB sin actualizar.** Corregido en M7. Se saltaba cualquier
   fichero que ya existiera con el mismo tamaño, y `export.pdb` crece en páginas de 4096 bytes: tras
   cambiar una playlist es fácil que mida lo mismo, y el CDJ veía la lista vieja con el audio nuevo.
2. ✅ **La CLI borraba la exportación aunque la transferencia hubiera fallado.** Corregido en M7: solo la
   borra si todo se ha escrito, y si algo falla no toca `export.pdb`.
3. ✅ **Los ids de pista cambiaban de una exportación a otra** porque `resolve_hashes` no tiene `ORDER BY`.
   Corregido en M7 con los ids explícitos. Las pistas de una playlist salían además sin orden; ahora van
   por fecha de añadido, como en la app.
4. ✅ **Typo `cpcu` en el Deployment del gateway.** Corregido el 2026-12-12. Kubernetes lo rechazaba
   y ArgoCD no había podido sincronizar el gateway desde octubre. La reserva de CPU baja además de
   500m a 100m, porque ningún nodo tenía 500m sin reservar.
5. **`/internal/*` accesible desde fuera** a través del ingress (§14).
6. ✅ **`GET /auth/youtube/cookies`** devolvía las cookies descifradas a cualquier token del usuario.
   Desde M12b solo responde a los servicios internos.
7. **Subidas grandes:** el temporal va a la capa escribible del contenedor y después se copia
   entre volúmenes; el ingress guarda el cuerpo entero en disco (§8.1).
8. **`GET /status`** devuelve los contadores globales de la cola a cualquier usuario autenticado
   (fuga menor de información en un servidor multiusuario).
9. **La CLI también sustituye el contenido del USB** en cada export (solo deja la playlist
   pedida). Cuando el servidor soporte el contenido explícito, la CLI puede adoptar el mismo
   `state.json` y la misma fusión; hasta entonces, conviene avisarlo en `bvault export`.
10. ✅ **Los análisis fallidos no terminaban nunca.** Corregido en M4. `Queue::fail` asignaba texto
    a una columna enum y Postgres rechazaba la sentencia siempre; el worker descartaba ese error.
    Una pista dañada se reanalizaba cada 5 minutos sin fin y su batch nunca se completaba.
    En producción había uno con 3.714 intentos; tras desplegar la corrección pasó a `dead` con su
    motivo (el archivo no es audio reconocible).
11. **El analizador guarda un bitrate equivocado** (`bvault-analysis/src/decode.rs`): el del audio
    descomprimido, 1411 kbps para cualquier MP3 a 44,1 kHz. El gateway ya devuelve el real,
    calculado con el tamaño y la duración, pero los **exports al USB siguen escribiendo el del
    análisis**. Arreglarlo en origen no corrige los análisis ya guardados, que son inmutables.
12. **Posible imprecisión en el BPM.** Con doce pistas sintéticas de tempo conocido, el error
    medido va del 0,07 % al 1,27 % (124 → 122,43). Un 1 % desplaza el beat grid un pulso entero
    en menos de un minuto. El audio de prueba es artificial y puede influir: hay que
    contrastarlo con pistas reales analizadas en rekordbox antes de tocar nada.
13. **Falla un doctest de `bvault-telemetry`** (`src/http.rs`, al ejemplo le falta importar
    `Router`), así que `cargo test --workspace` no termina en verde.
14. ✅ **Un vídeo que no existe tardaba varios minutos en fallar.** Corregido tras M12a en
    `yt-dlp-ingest/app.py`. YouTube responde ahora "This video is unavailable", el código solo daba
    por definitivo "Video unavailable" y agotaba los 11 intentos. Ahora se abandona al tercero
    (`UNAVAILABLE_ATTEMPTS`), porque cada intento prueba otra combinación de clientes y alguno
    puede salvarse. Queda sin comprobar si el aviso de cookies caducadas tiene el mismo problema.
15. **`yt-dlp` se instala desde `master` sin fijar versión.** Cada build de la imagen puede traer
    otra. Ayuda a seguir el ritmo de YouTube, pero impide reproducir un build que funcionaba.
16. ✅ **Ninguna versión nueva del `export-builder` podía arrancar.** Corregido el 2026-12-12. El
    Deployment declaraba el puerto 8080 y la sonda lo usaba, pero el servicio escucha en el 8081, así
    que desde octubre seguía atendiendo el pod anterior. Comprobado con una exportación real.
17. **Los nodos tienen la CPU reservada al 80–90 % y en uso al 8 %.** Las reservas impiden arrancar un
    pod extra al actualizar, así que los workers se reemplazan de uno en uno (`maxSurge: 0`). Conviene
    ajustar las reservas al consumo medido.
18. ✅ **Iniciar sesión hacía crecer la memoria del gateway hasta que Kubernetes lo mataba.** Corregido
    el 2026-12-12. Argon2 usa 19 MiB por contraseña y glibc no los devolvía al sistema. El límite de
    100 MiB que entró en vigor al corregir `cpcu` (punto 4) lo destapó. Con
    `MALLOC_MMAP_THRESHOLD_=1048576`, 200 inicios de sesión alcanzan 6 MiB. El límite queda en 256 MiB.
19. **`external-secrets` sale como `Unknown` en ArgoCD** porque `bvault-project` no admite el namespace
    `external-secrets` como destino. Funciona, pero ArgoCD no lo gestiona. Antes de añadirlo, comparar
    lo desplegado con el chart: al sincronizar podría cambiarlo.
20. ✅ **La forma de onda de las canciones largas salía mal, también en los CDJ.** Corregido el
    2026-12-12 en `bvault-analysis`. Solo se miraban los primeros 12,5 M de muestras: 4:43 a 44,1 kHz
    y 4:20 a 48 kHz, lo normal en YouTube. Las ondas generales estiraban esa parte, y la de detalle
    empezaba con el silencio que faltaba al final, así que en el CDJ iba descuadrada. Ahora se
    calculan con la canción entera; las cortas salen idénticas, byte a byte.
21. **Las canciones guardadas antes del 2026-12-13 llevan un análisis malo**, por los puntos 20 y 31. Decidido:
    **no se reanaliza toda la biblioteca**, porque casi todo lo antiguo es de una cuenta en desuso. Cada canción se
    rehace sola cuando alguien la vuelve a pedir (punto 32): al importar otra vez su playlist, desde la app o la
    CLI, o con `POST /analyze`. Mientras tanto se usa la anterior. Después hay que volver a exportar los USB.
22. ✅ **Las búsquedas esperaban a las descargas.** `yt-dlp-ingest` usaba los mismos dos hilos para
    ambas. Desde M12b, buscar y leer playlists tienen los suyos.
23. ✅ **La escritura de cue points no seguía el formato de rekordbox** (`bvault-core/src/anlz.rs`). Rehecha en M19. No
    afecta a ningún USB porque el análisis nunca genera cue points y la lista va siempre vacía. Con
    datos fallaría: las entradas de `PCOB` llevan otra marca (`PCP\x01` en vez de `PCPT`) y miden 24
    bytes en vez de 56; `PCO2` declara mal su cabecera y el número de cues; los nombres van en UTF-8 en
    vez de UTF-16; memory y hot cues se mezclan; y el `.DAT` no los recibe. Los tests solo miran que la
    etiqueta exista. De paso se corrigió otro fallo: `export.pdb` truncaba los BPM en vez de redondearlos (64,07 → 64,06).
24. ✅ **El análisis y el reproductor cuentan el tiempo desde puntos distintos.** Medido el 2026-12-13 contra
    los análisis de rekordbox de 48 canciones. rekordbox conserva el relleno inicial de un MP3 (1105
    muestras, unos 23–25 ms), igual que `symphonia`. Además, si la cabecera del MP3 la firma `LAME`,
    la cuenta como audio: otras 1152 muestras, 26 ms. Con `Lavc` (YouTube) o `Lame`, no. Se cumple en las
    48. Desde la revisión 3 el análisis usa el tiempo de rekordbox. Media3 quita parte
    de ese relleno: el servidor calcula cuánto (`bvault-core/src/mp3.rs`) y la app lo suma. Media3 quita 576 muestras
    más al empezar de cero que tras un salto; se usa el punto medio, con un error de ±7 ms.
25. ✅ **El beatgrid suponía que el primer golpe es el 1 del compás.** Corregido en la revisión 3: el 1 se
    busca donde cambia la música. Coincide con rekordbox en 86 de las 99 canciones con la rejilla en su
    sitio. Las demás se corrigen a mano (M20).
26. ✅ **Una exportación grande habría tumbado el `export-builder`.** Corregido en M7. Cargaba a la vez
    el análisis de todas las pistas: 206 MiB con 500 de cuatro minutos, y el pod tiene un límite de 100.
    Ahora las procesa de una en una (5 MiB). Medido en un PC de escritorio, no en el clúster.
27. **`validate_pdb` daba por inválido todo PDB con datos.** Corregido en M7. No contaba con las páginas que
    rekordbox reserva más allá del final del fichero. Solo se usa en los tests.
28. **`EXPORT_TTL_HOURS` no hacía nada**: el servicio lee `EXPORT_TTL_SECONDS`. Coincidía con el valor por
    defecto (24 h). Corregido en los manifiestos.
29. ✅ **Una exportación de más de unas 550 pistas superaría el minuto que espera el ingress.** Corregido en
    M8 para la app, que la pide en segundo plano (§10.4); la CLI sigue igual. Estimado el
    2026-12-12 con dos medidas en el clúster: 2 pistas en 0,74 s y 14 en 2,03 s. `POST /exports` responde
    cuando todo está generado.
30. **Reescribir `export.pdb` puede borrar el historial de reproducción** que un reproductor haya guardado
    en él. Sin confirmar: hace falta un CDJ.
31. ✅ **El beatgrid se separaba de la música, y las ondas no eran las de rekordbox.** Corregido el 2026-12-13
    (revisión 3), comparando con los análisis que hizo rekordbox de canciones presentes en el PC. El
    tempo se medía con los primeros 30 segundos: un error del 0,1 % deja la rejilla fuera de sitio en
    un par de minutos. Ahora se ajusta a la canción entera. Resultado:

    | Contra rekordbox | Antes | Ahora |
    |---|---|---|
    | Rejilla a menos de 25 ms de principio a fin, canciones usadas para ajustar | 1 de 75 | 61 de 76 |
    | Lo mismo, canciones **no** usadas para ajustar | 3 de 49 | 38 de 53 |
    | Tempo con un error menor del 0,03 %, canciones no usadas | 8 de 49 | 50 de 53 |
    | Altura de la onda de detalle, error medio sobre 31 | 4,5 | 1,1 |
    | Color de la onda de detalle, error medio sobre 7 | 3,1 | 0,8 |

    Las reglas de rekordbox, deducidas de sus archivos: la altura de `PWV5` y `PWV3` es 31 × pico²; la de
    `PWV4`, 127 × pico, y las dos son absolutas, sin normalizar por canción; `PWAV` sigue el volumen medio; el color
    compara el pico de tres bandas (hasta 200 Hz, 150–1500 Hz y desde 2500 Hz). Antes, medios y agudos
    salían casi siempre a cero. La luminancia de `PWV4` y la blancura de `PWAV` son solo aproximadas, y
    las ondas de tres bandas del CDJ-3000 (`PWV6` y `PWV7`) siguen sin parecerse lo bastante.
    **Las canciones de tempo variable siguen sin rejilla buena**, y la música analizada es sobre todo
    electrónica de 4×4: con otros géneros no está medido. Las canciones no están en el repositorio,
    así que los tests usan audio sintético.
32. ✅ **Volver a descargar una canción conservaba su análisis viejo.** Corregido el 2026-12-13. El `gateway`
    solo miraba si había un análisis, no de qué versión. Por eso la corrección del punto 20 no llegaba a
    las canciones que el servidor ya tenía: la onda quedaba plana a partir de 4:20–4:43. La versión
    vive ahora en el almacén (`bvault_store::artifact::REVISION`) y todos preguntan lo mismo
    (`is_current`). Al desplegar, **el `analysis-worker` va antes que el `gateway`**: uno viejo daría por
    buenos los análisis anteriores. Importar de nuevo una playlist también rehace las canciones que no hace
    falta descargar. Desplegado y comprobado en el clúster con una playlist de prueba.
33. ✅ **Un MP3 con un solo trozo dañado no se podía analizar.** Corregido el 2026-12-13. Ahora ese trozo
    cuenta como silencio y se sigue, como hace un reproductor.
34. **Desplegar falla la mitad del día.** Visto el 2026-12-13: `ImagePullBackOff`, "authorization token has
    expired". El permiso de ECR dura 12 horas y `ecr-secret` se renueva cada 24
    (`bvault-manifests/apps/eso-consumer/eso-secrets.yaml`). También afectaría a un pod que se mueva a un nodo sin la
    imagen. **Propuesto, sin hacer:** `refreshInterval: 8h`. Mientras tanto se renueva a mano:
    `kubectl annotate externalsecret ecr-secret -n bvault-prod force-sync=$(date +%s) --overwrite`.
