# SoundCloud como fuente — Investigación

| | |
|---|---|
| **Estado** | Decidido: se hará con cuenta, en el [hito M25](milestones.md#m25--soundcloud-tu-cuenta-tus-me-gusta-y-su-buscador). Sin construir |
| **Actualizado** | 2026-12-29 |
| **Idea** | SoundCloud como una fuente más en Añadir, junto a YouTube, Soulseek, Google Drive y Este móvil |

**Cómo leerlo.** ✅ comprobado midiendo o en una fuente primaria · 🟡 contado por terceros o deducido · ❓ sin comprobar.

## 1. Conclusión

**Funciona hoy, sin cookies ni cuenta, y con el software que ya tenemos desplegado.** El mismo `yt-dlp-ingest`
que baja de YouTube bajó y analizó una pista de SoundCloud en el clúster en 42 s, sin cambiar nada ✅.

- **Sin cuenta** se obtiene AAC de 160 kbps. Sirve para escuchar y preparar; es calidad parecida a la de YouTube, no
  la de un WAV o un 320.
- **Con cuenta** se añaden los archivos originales que algunos autores ofrecen, y con Go+ (de pago) el AAC de 256 kbps.
- **Hay pistas imposibles**: las de sellos grandes van cifradas (DRM). Ningún programa serio las baja, y
  nosotros tampoco vamos a saltarnos el cifrado.
- Para **breaks, edits y bootlegs** es muy buena fuente: en esas búsquedas casi todo está disponible. Para éxitos
  comerciales, mala.

**Decidido el 2026-12-29:** siempre con la cuenta de cada usuario, nunca como invitado, y sin la API oficial. Lo medido
con una cuenta gratuita está en el [§9](#9-con-cuenta-medido-el-2026-12-29).

## 2. Qué se puede bajar

Medido el 2026-12-13 como invitado, desde tu red: 14 búsquedas, 696 pistas distintas ✅.

| Pistas | Qué pasa |
|---|---|
| **82 %** (570) | Se pueden bajar enteras |
| **14 %** (100) | Solo cifradas (DRM): imposible |
| **4 %** (26) | De Go+: sin cuenta solo dan un avance de 30 s |

Depende muchísimo del género:

| Búsqueda | Disponibles | | Búsqueda | Disponibles |
|---|---|---|---|---|
| breakbeat | 50 de 50 | | drum and bass | 48 de 50 |
| nu skool breaks | 50 de 50 | | techno | 44 de 49 |
| breakbeat bootleg free download | 50 de 50 | | reggaeton | 43 de 50 |
| tech house free download | 50 de 50 | | Calvin Harris | 28 de 50 |
| breaks remix | 47 de 50 | | Ozuna | 9 de 50 |
| afro house | 50 de 51 | | Fred again | 7 de 50 |

Es una muestra de lo que devuelve su buscador, no de todo el catálogo.

## 3. Calidad

| Formato | Quién lo obtiene | Comentario |
|---|---|---|
| AAC 96 kbps | Cualquiera | Es lo único que hay en el 14 % de las disponibles: el autor subió un archivo malo |
| **AAC 160 kbps** | Cualquiera | Lo normal: 484 de 570 ✅. En las dos que se midieron, los agudos llegan a unos 17–18 kHz |
| AAC 256 kbps | Go+, de pago | SoundCloud lo compara con un MP3 de 320 [1]. Solo si el autor subió buena calidad [2] |
| **Archivo original** (WAV, FLAC, MP3…) | Con cuenta, si el autor lo permite | 34 de 696 ✅. Sin cuenta, el servidor lo niega siempre (12 de 12) ✅ |

- Los MP3 de 128 y los Opus se están retirando [2][3]. Las guías que los mencionan están anticuadas.
- **No hay que convertir a MP3.** El servicio actual convierte todo a MP3 de 320: la pista de prueba pasó de 3,0 a
  5,9 MB ✅. Recomprimir no añade calidad, solo puede quitarla. El M4A original ya lo aceptan el servidor, el análisis y la exportación, y
  el CDJ-2000 y el XDJ-700 leen AAC.

### "Free download" casi nunca es una descarga de SoundCloud

Muchas pistas llevan un botón de "free download" que es un enlace a **otra web**, sobre todo Hypeddit, DropLoud y
PumpYourSound ✅. Piden seguir, dar "me gusta" o un correo. Automatizarlas sería otro proyecto, frágil y
distinto para cada web. Lo razonable es enseñar el enlace y que lo abras tú: ahí suele estar el WAV o el 320.

En junio de 2026 SoundCloud dejó de permitir que esas webs obligaran a seguir al autor, y en agosto empezó
a probar la venta de descargas dentro de la propia plataforma [4].

## 4. ¿Cookies de inicio de sesión?

**No hacen falta para empezar.** Buscar, abrir enlaces, playlists públicas y los "me gusta" públicos de un usuario
funcionan sin cuenta ✅.

| | Sin cuenta | Con cuenta gratuita | Con Go+ |
|---|---|---|---|
| AAC 160 kbps | ✅ | ✅ | ✅ |
| Archivos originales permitidos | ❌ | 🟡 sí | 🟡 sí |
| Canción entera de las pistas de Go+ | ❌ 30 s | ❌ | 🟡 sí, si no llevan DRM |
| AAC 256 kbps | ❌ | ❌ | 🟡 casi siempre [5] |
| Pistas con DRM | ❌ | ❌ | ❌ |

Las columnas con cuenta no las hemos probado: salen del código de yt-dlp y de sus usuarios.

**Si algún día se usa una cuenta:**

- No se necesita el archivo entero de cookies, solo una: `oauth_token`. El usuario y la contraseña no sirven, yt-dlp
  no los admite ✅. Se puede guardar cifrada, igual que hoy la sesión de YouTube.
- **Empeora los límites** 🟡: con cuenta hay avisos de bloqueo temporal tras unas 60–70 pistas [6], y tras unas 10 si
  son originales [7]. Quien avisó del primero dice que sin cuenta no le pasa.
- El token a veces se rechaza sin motivo claro, y yt-dlp sigue entonces como invitado **sin dar error** [8]. Habría
  que avisarlo en la app.
- SoundCloud puede cerrar la cuenta. Mejor una aparte que la tuya.

## 5. Estado del software

| Proyecto | Estado | ¿Nos sirve? |
|---|---|---|
| **yt-dlp** | ✅ Muy activo. Nueve cambios en su parte de SoundCloud entre octubre de 2025 y julio de 2026 | **Sí, y ya lo tenemos** |
| scdl | ✅ Activo (4.200 ★). Desde la versión 3 funciona sobre yt-dlp | No aporta nada más: mismos límites, también con el DRM [9] |
| soundcloud.py | 🟡 Pequeño (47 ★), último cambio en abril de 2026 | Solo consulta datos; yt-dlp ya lo hace |
| cobalt | 🟡 Último cambio en abril de 2026 | Pensado como web, no para integrarlo |
| soundcloud.ts, soundcloud-lib | ❌ Archivado y sin cambios desde 2024 | No |
| **API oficial** | ✅ Abierta de nuevo, pero solo con suscripción Artist Pro [10] | No: prohíbe expresamente copiar el audio [11] |

**Lo que se rompe y cada cuánto.** SoundCloud no ofrece esto a nadie, así que cambia sin avisar. En 2026:

- Febrero y mayo: dejó de encontrarse el identificador que usa su web (`client_id`). Desde mayo su portada a veces
  está detrás de una protección contra robots, y la incidencia sigue abierta [12]. Hoy funciona ✅.
- Abril: varios formatos empezaron a fallar. Arreglado el mismo día.
- **DRM**: hay varios avisos desde julio. yt-dlp responde que no lo admitirá nunca [13].

Se arregla actualizando yt-dlp, o sea, reconstruyendo la imagen. Conviene además guardar el último `client_id` que
funcionó: hoy cada pod lo busca por su cuenta y lo pierde al reiniciarse.

## 6. Qué falta para hacerlo bien

Pegar un enlace por la CLI ya funciona, pero con fallos que hay que arreglar antes de ponerlo en la app:

| Problema | Comprobado | Arreglo |
|---|---|---|
| **De una pista de Go+ se baja el avance de 30 s como si fuera la canción**, sin error | ✅ 6 de 6 ofrecen solo eso | Rechazar los formatos `preview` y decir por qué |
| Con DRM, el error no está entre los definitivos y se reintenta hasta 10 veces | Leído en el código | Darlo por definitivo, con un mensaje claro |
| Convierte a MP3 de 320 | ✅ | Guardar el M4A tal cual; el original, si lo hay, tal cual |
| La pista aparece como descargada de "YouTube" | ✅ | Añadir `soundcloud` como fuente |
| El gateway acepta **cualquier** dirección y yt-dlp la abre desde dentro del clúster | Leído en el código | Aceptar solo enlaces de YouTube y SoundCloud |

*El plan en dos pasos que sigue quedó superado el 2026-12-29: se hace solo con cuenta (M25).*

**Paso 1, sin cuenta (unos 2–3 días).** Tarjeta de SoundCloud en Añadir; buscar, pegar un enlace o usar Compartir
desde su app; playlists y "me gusta" públicos. Cada resultado dice si está disponible, si es de Go+ o si tiene DRM
**antes** de elegirlo, y enseña el enlace de "free download" del autor si lo hay.

**Paso 2, con cuenta (1–2 días), solo si hace falta.** Guardar el `oauth_token` y pedir primero el archivo original.

**Una idea a medio plazo:** usar SoundCloud para descubrir y Soulseek para bajar. Los edits y bootlegs están aquí, y allí
puede estar el mismo tema en WAV o 320. La búsqueda con IA ya consulta YouTube para averiguar nombres; SoundCloud
encajaría igual.

## 7. Lo que dicen sus condiciones

Las condiciones de uso (versión del 1 de diciembre de 2026) prohíben copiar, extraer o capturar el contenido **salvo con
su botón de descarga, si el autor lo permite**, y también eludir la protección de copia [14]. Es decir:

- Descargar originales permitidos desde la web está dentro de las normas.
- Guardar el AAC de una pista cualquiera, con cuenta o sin ella, **no lo está**, igual que ocurre con YouTube. Arriesgas
  que bloqueen la cuenta o la dirección.
- Que una pista se pueda bajar no da derechos sobre ella.

## 8. Decisiones tuyas

Tomadas el 2026-12-29: se hace (M25), siempre con cuenta, con inicio de sesión por correo o con Google, y sin Go+.

## 9. Con cuenta: medido el 2026-12-29

Con una cuenta gratuita, yt-dlp `2026.12.22` en el PC y tu red ✅.

**Qué cambia con la cuenta.** Solo los originales: antes 0 de 12, ahora salen. Las pistas normales dan lo mismo que
sin cuenta (AAC 160 o 96), las de Go+ siguen siendo 30 s y las de DRM siguen fallando.

**Qué se bajaría de tus me gusta** (los 124 primeros):

| Pistas | Calidad |
|---|---|
| 12 (10 %) | **Original** |
| 106 (85 %) | AAC 160 kbps |
| 3 | Baja calidad: AAC 96 o MP3 128 |
| 3 | Con DRM: imposible |
| 0 | De Go+ |

Además, **78 de esos 124 llevan un enlace a otra web** para descargarlos (Hypeddit y similares). En una búsqueda de
«nu skool breaks», 17 de 50 tenían original.

**Cómo son los originales.** De 11 bajados o comprobados, 8 eran MP3 de unos 320 kbps, 1 MP3 de 128, 1 WAV y 1 AIFF
de 16 bits a 44,1 kHz (33 MB). Es lo que subió el autor: puede ser peor que el AAC.

**De qué depende la calidad**, sin suscripción:

1. **Si el autor permite descargar** y le quedan descargas: el archivo que subió, tal cual.
2. **Si no**: el AAC que SoundCloud saca de ese archivo, de 160 kbps casi siempre, de 96 si el archivo era malo.
3. **Si es de un sello con acuerdos**: DRM o Go+, y no se puede.

No depende de nada nuestro. **No se convierte a MP3**: un M4A de AAC 96 se guardó tal cual (2,6 MB) y el AIFF también.

**Límite de los originales.** Pedir el enlace de un original da 10 seguidos y luego un 429 que dura menos de un minuto.
A 8 por minuto no cortó nunca (23 seguidos). No se sabe si cuenta por cuenta o por dirección, y yt-dlp tampoco lo sabe
([incidencia 15093](https://github.com/yt-dlp/yt-dlp/issues/15093)). Las pistas normales no tienen este límite.

**De dónde sale cada lista**, todo de la API interna que usa la web, la misma que usa yt-dlp:

| Lista | Dónde |
|---|---|
| Me gusta | `users/{id}/track_likes`, de 200 en 200 |
| Playlists que te gustan y las que te prepara SoundCloud | `me/library/all` |
| Tus playlists | `users/{id}/playlists_without_albums` |
| Búsqueda | `search/tracks` |

**Qué aporta yt-dlp y qué no:**

- **Sí**: encontrar el `client_id`, validar la sesión, imitar a Chrome frente a DataDome, paginar, reintentar, elegir
  el original o el mejor AAC, marcar los avances, detectar el DRM, y bajar y montar el HLS.
- **No**: sus listas solo traen el enlace y el título de cada pista, no si se puede bajar
  ([incidencia 17120](https://github.com/yt-dlp/yt-dlp/issues/17120), abierta). Para marcarlas se lee el JSON que ya
  devuelve su cliente. Abrir cada pista con yt-dlp no sirve: pide el enlace del original y gasta el límite.
- Si la sesión no vale, sigue como invitado sin error. Hay que comprobarlo antes.

**Inicio de sesión.** yt-dlp solo acepta la cookie `oauth_token`; la entrada con usuario y contraseña está
desactivada en su código. **Probado en el emulador con tu cuenta de Google** (Android 16): la página de SoundCloud en
una ventana integrada de la app deja entrar con Google sin bloqueo. Google se abre en una ventana aparte y vuelve sola.
Queda `oauth_token` en `m.soundcloud.com`, válido un año, más un `oauth_refresh_token` de seis meses. yt-dlp lo acepta.
Google dice bloquear estas ventanas desde 2021
([Google](https://developers.googleblog.com/2021/06/upcoming-security-changes-to-googles-oauth-2.0-authorization-endpoint.html)),
así que puede cambiar. La salida, entonces, es crear una contraseña de SoundCloud: SoundCloud permite las dos formas de
entrar a la vez ([SoundCloud](https://help.soundcloud.com/hc/en-us/articles/115003447847)).

## Cómo se midió

- yt-dlp `2026.12.12` (rama principal) en un PC, como invitado y sin caché, y la versión desplegada en el clúster con la
  cuenta de demostración.
- Las 696 pistas se clasificaron leyendo su ficha, sin bajar el audio. De 25 "disponibles", tomando una de cada siete,
  las 25 daban un formato completo; de 6 de Go+, las 6 solo el avance; de 6 con DRM, las 6 dieron error.
- Solo se bajaron tres pistas, con licencia Creative Commons o sin derechos reservados según su ficha.

## Fuentes

1. [High Quality Streaming](https://help.soundcloud.com/hc/en-us/articles/360051838074) — ayuda de SoundCloud
2. [Audio Streaming Formats](https://help.soundcloud.com/hc/en-us/articles/53385714099611-Audio-Streaming-Formats) — ayuda de SoundCloud
3. [Introducing AAC HLS on SoundCloud APIs](https://developers.soundcloud.com/blog/api-streaming-urls) — blog de desarrollo, 2025
4. [SoundCloud downloads are changing](https://ra.co/news/86182) — Resident Advisor, octubre de 2026
5. [Go+ no siempre encuentra el de 256 kbps](https://github.com/yt-dlp/yt-dlp/issues/17948) — yt-dlp, abierta
6. [Límite de peticiones con token](https://github.com/scdl-org/scdl/issues/566) — scdl, abierta
7. [Límite con los archivos originales](https://github.com/yt-dlp/yt-dlp/issues/15093) — yt-dlp, abierta
8. [Avisar del fallo de inicio de sesión](https://github.com/yt-dlp/yt-dlp/issues/17120) — yt-dlp, abierta
9. [DRM en scdl](https://github.com/scdl-org/scdl/issues/593) — scdl, abierta
10. [Claves de la API en autoservicio](https://developers.soundcloud.com/blog/vibe-coding-ai-agent-docs-self-serve-api-keys) — blog de desarrollo
11. [Condiciones de la API](https://developers.soundcloud.com/docs/api/terms-of-use)
12. [No se encuentra el `client_id`](https://github.com/yt-dlp/yt-dlp/issues/16742) — yt-dlp, abierta
13. [Petición de admitir los formatos cifrados](https://github.com/yt-dlp/yt-dlp/issues/17335) — yt-dlp, rechazada
14. [Condiciones de uso](https://soundcloud.com/terms-of-use)
