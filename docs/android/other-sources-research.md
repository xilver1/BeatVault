# Bandcamp, Beatport, TIDAL y Spotify como fuentes — Investigación

| | |
|---|---|
| **Estado** | Investigación. Nada construido ni decidido todavía |
| **Actualizado** | 2026-12-13 |
| **Relacionado** | [SoundCloud](soundcloud-research.md) · hitos [M17 y M18](milestones.md#m17--spotify-investigación) |

**Cómo leerlo.** ✅ comprobado midiendo o en una fuente primaria · 🟡 contado por terceros o deducido · ❓ sin comprobar.

No se ha usado ninguna cuenta ni se ha bajado audio. Los proyectos de terceros **se han leído, no ejecutado ni clonado**.

## 1. Conclusión

**Ninguna sirve como SoundCloud, para pegar un enlace y bajar la canción.** Sirven para otras dos cosas:

| | ¿Audio? | ¿Cuenta? | Para qué nos sirve |
|---|---|---|---|
| **Bandcamp** | Sí, **lo que hayas comprado**, en FLAC, WAV, AIFF o MP3 320 | Sí, cookies de sesión | **Traer tus compras.** La mejor de las cuatro |
| **Beatport** | Sí, **lo que hayas comprado**, en MP3, WAV o AIFF | Sí | Comprar en su web y subir el archivo. Sin API para nosotros |
| **Spotify** | No: cifrado | **No**, para playlists públicas | **Leer playlists** y buscar las canciones en Soulseek |
| **TIDAL** | Solo con cuenta de pago y contra sus condiciones | Sí | Leer playlists, si las tienes allí |

**Recomendación:** leer playlists públicas de Spotify desde su página incrustada, sin cuenta, y buscarlas en Soulseek. Después,
Bandcamp para tus compras. Beatport ya funciona descargando a mano.

**Lo que queda fuera:**

- **Romper cifrado** (audio de Spotify, o el modo cifrado de Beatport): no se integra, igual que el DRM de SoundCloud.
- **Guardar el streaming de TIDAL o Beatport con una cuenta de pago:** en sus formatos normales no hay cifrado que romper,
  pero va contra lo que se contrata, pone en riesgo una cuenta tuya y exige darle la sesión a un programa de
  terceros. No lo recomiendo.

## 2. Bandcamp

- **Comprado:** FLAC, WAV, AIFF, ALAC, MP3 320 y otros, según las herramientas que lo descargan 🟡 [1][2]. Es calidad
  de tienda. Para el CDJ, mejor AIFF: nuestra exportación no cuenta el FLAC entre los formatos que lee ✅.
- **Sin comprar:** su web deja escuchar un MP3 de 128 kbps 🟡. Peor que SoundCloud; no merece la pena.
- **Gratis o "pon tu precio":** existen, pero no pudimos medir cuántas hay.

**Rechaza a algunos programas, no a todos.** Nuestra prueba recibió una comprobación antirrobots en 64 de 64
páginas de canciones, y yt-dlp en 10 de 10 ✅. El código de bandcampsync explica por qué: Bandcamp rechaza ciertas versiones de Chrome simuladas,
incluida la genérica que usamos, y **deja pasar otras** 🟡 [1]. No lo hemos comprobado. Es un juego del gato y el ratón:
lo que pasa hoy puede dejar de pasar mañana. A yt-dlp también le ocurre [3][4].

**Cookies:** para tus compras, sí: la sesión exportada del navegador [1]. La imprescindible es `identity`: si falta, el programa no empieza.

| Herramienta | Estado (✅ GitHub, 2026-12-13) |
|---|---|
| **bandcampsync** | Activa: versión 0.9.0 de noviembre de 2026. Baja solo las compras nuevas, FLAC por defecto. La candidata |
| bandcamp-dl | Con cambios en noviembre de 2026. Baja álbumes, no tus compras |
| bandcamp-downloader | Sin cambios desde agosto de 2025 |
| bandcamp-collection-downloader | Sin cambios desde octubre de 2024 |

Se rompe de vez en cuando: bandcampsync tuvo avisos por cambios de la web en mayo y noviembre de 2026, ya cerrados ✅.
Sus normas prohíben la extracción automática de datos 🟡 [5].

## 3. Beatport

- **Compras:** MP3, y WAV o AIFF pagando 0,70 más por pista, también después de comprarla ✅ [6].
- **Volver a descargar:** hasta veinte veces con cuenta gratuita, según su ayuda de 2024, y sin límite con suscripción ✅ [7].
- **Suscripción:** de 10,99 a 34,99 € al mes ✅ [8]. Se escucha en AAC de 256 o FLAC, dentro de programas de DJ
  compatibles [9]. Las 1.000 pistas sin conexión son de los planes desde 29,99 €, y no salen como archivos a un USB 🟡.
- **API:** solo para socios 🟡 [10]. Hay proyectos que entran con la clave de la propia documentación de Beatport; no
  es una base seria.
- **yt-dlp:** solo contempla el **avance** de la canción, a 96 kbps, y esa parte no se toca por una avería desde hace años ✅.

**Qué hacer:** nada nuevo. Compras, descargas y lo subes a BeatVault como cualquier archivo.

## 4. TIDAL

- **API oficial:** permite leer playlists y tu colección con tu permiso 🟡 [11]. El audio solo sale por su propio
  reproductor, no como archivo 🟡.
- **Para pinchar:** plan con extensión de DJ, 19,99 $ al mes en su web 🟡 [12], dentro de rekordbox, Serato o djay.
- **yt-dlp:** no lo admite ✅.
- ❓ No pudimos leer sus condiciones para desarrolladores: la página no carga sin navegador.

| Herramienta | Estado (✅ GitHub, 2026-12-13) |
|---|---|
| tidal-sdk-web (oficial) | Muy activa. Reproduce, no descarga |
| python-tidal | Activa: versión 0.9.0 de diciembre de 2026. No oficial |
| streamrip | Versión 2.2.0 de marzo de 2026. Guarda el streaming |
| tiddl | Versión 3.4.4. Guarda el streaming, hasta 24 bits. Solo habla con TIDAL ✅ |
| Tidal-Media-Downloader | Sin versión nueva desde 2022 |

## 5. Spotify

**Audio: no.** yt-dlp lo tiene en su lista de sitios con DRM y lo rechaza ✅. Las condiciones prohíben facilitar copias
permanentes de su contenido ✅ [13].

**"Descargar de Spotify" suele ser otra cosa.** spotDL (27.000 ★, versión 4.6.0 de octubre de 2026) lee la playlist y
baja el audio **de YouTube** ✅. La calidad es la de YouTube, que BeatVault ya tiene.

**Presión legal.** En octubre de 2026 los abogados de Spotify lograron que se retirara SpotiFLAC, que usaba su catálogo
para bajar las canciones de otros servicios 🟡 [14].

### Leer tus playlists: sí, y responde a parte de M17

| Pregunta | Respuesta |
|---|---|
| ¿Qué playlists se pueden leer? | Solo **las tuyas**. De las demás dan el nombre, no las canciones ✅ [15]. Las editoriales de Spotify dan error ✅ |
| ¿Viene el ISRC? | Sí. Lo quitaron en febrero y lo devolvieron en marzo de 2026 ✅ [16] |
| ¿Qué exige? | Premium para el dueño de la app, y cinco usuarios como máximo ✅ [17] |
| ¿Lo permiten? | 🟡 Dudoso. Dejan pasar los datos de tus playlists a otro servicio [18], pero prohíben facilitar la descarga de su contenido |
| ¿Y sin API? | **Sí: la página incrustada** (`open.spotify.com/embed/playlist/…`), ver abajo. O importar un CSV ❓ |

**La página incrustada es el mejor camino.** Es la que se usa para poner una playlist en una web, y lleva la lista dentro en
JSON. Lo probamos con una petición normal, sin cuenta ni clave: 50 canciones con título, artista y duración ✅.

- Da hasta unas 100 canciones 🟡. Para el resto, los proyectos usan un permiso anónimo que sale en esa misma página; es más frágil.
- No trae el ISRC ✅. Para buscar en Soulseek no hace falta: bastan nombre y duración.
- La playlist tiene que ser pública 🟡. Aquí sí valió una editorial de Spotify, que la API no da ✅.
- No es oficial: puede cambiar sin avisar. Conviene dejar el CSV como alternativa.

**Cómo acierta spotDL.** Su código puntúa cada resultado, y esas reglas nos sirven para Soulseek ✅:

- Descarta si el título se parece menos del 60 % o el artista menos del 70 %.
- La duración cuenta mucho: con 14 segundos de diferencia ya lo descarta.
- Resta 15 puntos por cada palabra como *remix*, *live* o *cover* que no esté en la canción buscada.

**Para DJ hay que cambiarlo:** "Extended Mix" y "Radio Edit" duran distinto, y muchas veces quieres precisamente la larga.

El **ISRC** identifica la grabación exacta, pero Soulseek busca por nombre de archivo: ayuda a saber si ya tienes una
pista, no a encontrarla.

**Por medir:** con cuántas canciones de tres playlists tuyas acierta la búsqueda de Soulseek.

## 6. Proyectos de terceros, leídos por dentro

Se miró a qué servidores se conectan, qué te piden y si hacen algo raro. Es una lectura rápida, no una auditoría, y **no cubre los
ejecutables ya compilados** que algunos publican: ahí no se puede saber si coinciden con el código.

| Proyecto | Qué hace | Qué pide | Lo que se ve en el código |
|---|---|---|---|
| **bandcampsync** | Baja tus compras | Cookies | Limpio. Puede avisar a una dirección que pongas tú |
| **bandsnatch** | Lo mismo, en Rust | Cookies | Limpio. No trata la comprobación antirrobots |
| bandcamp-dl | Guarda el MP3 de 128 | Nada | Limpio |
| free-bandcamp-downloader | Baja lo gratuito, también lo que pide correo | Nada; usa un correo temporal | Limpio |
| **spotDL** | Lee Spotify y baja de YouTube | Nada | Limpio. Trae SoundCloud y Bandcamp como fuentes |
| **sunnify** | Lo mismo; playlists desde la página incrustada | Nada | Limpio. El mejor ejemplo para copiar la idea |
| spotify-dl (Node) | Lo mismo | Nada | Ejecuta como código el patrón de nombres. Descuidado, no malicioso |
| tiddl | Guarda el streaming de TIDAL | Sesión de TIDAL | Solo habla con TIDAL |
| beatportdl | Guarda el streaming de Beatport | Usuario y contraseña, plan de pago | Solo habla con Beatport. **Admite la contraseña en un archivo sin cifrar** |
| orpheusdl-beatport | Lo mismo | Usuario y contraseña, plan de pago | Solo habla con Beatport. Sin pérdida, solo con el plan más alto |
| BeatPort-Digger | Lo mismo, con interfaz | Usuario y contraseña | Solo habla con Beatport. Nuevo y con pocos usuarios; descifra audio: fuera |
| Mornye | Busca en otros servicios lo que ves en Spotify | Extensiones de terceros | **Evitar:** el audio llega por extensiones que nadie revisa |

### Sospechosos: no tocar

- **`b0rut/BeatportDownloaderPRO`**: 18 archivos y **ni una línea de código**. Capturas y enlaces a una web.
- **`SUNO-ENH/ShuShuzinhuu-SpotiFLAC-Extractor-Daemon`**: se anuncia como descargador en Python y no tiene Python. El nombre, la
  descripción y el texto hablan de cosas distintas. Patrón típico de cebo.
- **`spotiflac-app/spotiflac`**: tiene código, pero apareció en noviembre de 2026, justo después de retirarse el original, y se presenta como
  "oficial". No pudimos confirmar que sea del mismo autor.

### Un hallazgo para SoundCloud

[sc-gate-dl](https://github.com/D3SOX/sc-gate-dl) automatiza las webs de "free download" (Hypeddit, DropLoud, PumpYourSound y
otras seis), que la [investigación de SoundCloud](soundcloud-research.md) dio por otro proyecto. Está activo y deja el WAV o FLAC si lo hay. Pero necesita un
navegador y una cuenta de SoundCloud de usar y tirar, con la que sigue, da "me gusta" y comenta por ti. Es acción falsa hacia
el autor y puede costar la cuenta: mejor seguir enseñando el enlace.

## 7. Si se hace algo, en este orden

1. **Pegar un enlace de playlist pública de Spotify**, leer la página incrustada y buscar cada canción en Soulseek con reglas
   como las de spotDL. Código propio: es poco y evita una dependencia entera.
2. **Importar un CSV**, para TIDAL, playlists privadas o si lo anterior se rompe.
3. **Compras de Bandcamp** con bandcampsync, tras probarlo con una cuenta que tenga alguna.

## 8. Decisiones tuyas

1. ¿Dónde tienes las playlists: Spotify, TIDAL o ninguno? ¿Son públicas?
2. ¿Compras en Bandcamp o en Beatport?
3. ¿Esto va antes o después de SoundCloud y de M19?

## Cómo se midió

- **Bandcamp:** 8 búsquedas como invitado y 64 páginas de canciones, una por segundo, con curl_cffi; 10 de ellas
  también con yt-dlp `2026.12.12`. Como las páginas no cargaron, no hay datos de precios ni de descargas gratuitas.
- **Herramientas:** fechas y versiones de la API de GitHub. El código se leyó por web, en busca de direcciones, contraseñas y ejecución
  de código ajeno. En spotiflac y Mornye, los más grandes, solo 170 archivos de cada uno. No se instaló ni ejecutó ninguna, salvo yt-dlp.
- **Spotify:** una sola petición a la página incrustada de una playlist.
- **Lo demás:** documentación oficial cuando se pudo abrir. Lo marcado 🟡 viene de buscadores o de terceros.

## Fuentes

1. [bandcampsync](https://github.com/meeb/bandcampsync)
2. [bandcamp-collection-downloader](https://github.com/Ezwen/bandcamp-collection-downloader) — lista de formatos
3. [Comprobación antirrobots, septiembre](https://github.com/yt-dlp/yt-dlp/issues/17618) — yt-dlp, abierta
4. [Comprobación antirrobots, noviembre](https://github.com/yt-dlp/yt-dlp/issues/18029) — yt-dlp, cerrada
5. [Normas de Bandcamp sobre IA y extracción](https://www.remio.ai/post/bandcamp-ai-ban-restricts-generative-audio-and-data-scraping) — resumen de terceros
6. [Pasar de MP3 a sin pérdida](https://support.beatport.com/hc/en-us/articles/8980748912020-Upgrading-Purchased-tracks-from-MP3-to-Lossless) — ayuda de Beatport, mayo de 2026
7. [Volver a descargar compras](https://support.beatport.com/hc/en-us/search?query=re-download+purchased) — ayuda de Beatport
8. [Planes de Beatport](https://stream.beatport.com/)
9. [Formatos de Beatport Streaming](https://support.beatport.com/hc/en-us/search?query=file+formats) — ayuda de Beatport
10. [API de Beatport](https://apis.io/providers/beatport/) — directorio de terceros
11. [API de TIDAL](https://github.com/api-evangelist/tidal) — ficha de terceros
12. [TIDAL para DJ](https://tidal.com/djs)
13. [Condiciones para desarrolladores de Spotify](https://developer.spotify.com/terms)
14. [Retirada de SpotiFLAC](https://androidauthority.com/spotify-spotiflac-legal-notice-takedown-3725957) — Android Authority
15. [Cambios de febrero de 2026](https://developer.spotify.com/documentation/web-api/references/changes/february-2026) — Spotify
16. [Cambios de marzo de 2026](https://developer.spotify.com/documentation/web-api/references/changes/march-2026) — Spotify
17. [Acceso de desarrolladores](https://developer.spotify.com/blog/2026-02-06-update-on-developer-access-and-platform-security) — Spotify
18. [Política para desarrolladores](https://developer.spotify.com/policy) — Spotify
