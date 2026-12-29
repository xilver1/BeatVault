# Calidad real del audio: engaños, señales y un criterio único

Investigado el 2026-12-15, a raíz de M23 (§11.2 de `technical-design.md`). Pregunta: cómo juzgar la
calidad de una canción por lo que suena, sea cual sea su formato, sin fiarse de lo que dice el archivo.

## La idea de fondo

La calidad de un audio es la del **paso más pobre por el que pasó**. Un MP3 de 128 convertido a FLAC
sigue sonando a 128, y un Opus convertido a MP3 de 320 sigue sonando al Opus. Ni el formato,
ni los kbps, ni la frecuencia de muestreo, ni los bits del archivo dicen nada por sí solos: se pueden
inflar todos. Lo que no se puede inflar es lo que se perdió por el camino.

## Los engaños conocidos y su huella

| Engaño | Qué dice el archivo | Huella | ¿Se detecta? |
|---|---|---|---|
| MP3 128–256 convertido a MP3 320 o FLAC | 320 / sin pérdida | Escalón plano en 16,8–19,6 kHz según el bitrate | Sí, por el corte |
| AAC 128–192 convertido | ídem | Escalón en 17,3 (ffmpeg 128), 18,6 (Apple 128), 19,4–19,7 (192) | Sí, por el corte |
| Opus (~130 kbps) convertido | ídem | Línea fija en 20,0–20,3 kHz, cualquiera que sea el bitrate | Solo como «no es sin pérdida»; el bitrate no se ve |
| MP3 320 convertido a FLAC | sin pérdida | Escalón en ~20,3 kHz | Sí, como «viene de un 320» |
| MP3 V0, AAC 256, Vorbis q6+ convertidos | sin pérdida | Sin corte visible (llegan a ~21,4–21,6 kHz) | No por el corte; solo con pruebas estadísticas caras |
| Hi-res falso: 44,1/48 kHz subido a 96/192 kHz | 96 kHz | Nada por encima de ~22–24 kHz | Sí, por el corte |
| Hi-res falso: 16 bits rellenados a 24 | 24 bits | Los 8 bits bajos siempre a cero, o suelo de ruido en -96 dBFS | Sí, contando bits |
| lossyWAV (FLAC «con pérdida») | sin pérdida | Bits bajos a cero por bloques («wasted bits» en las subtramas FLAC) | Sí, leyendo esa marca |
| Mono duplicado como estéreo | estéreo | Izquierda y derecha idénticas | Sí, comparando canales |
| Master saturado («loudness war») | — | Picos planos en 0 dBFS (3 o más muestras seguidas), DR bajo | Sí, pero es del master: igual en todas las copias |

Cortes de referencia medidos sobre el mismo master (simpleaudiospectral): LAME 128 → 16,8 kHz, 160 → 17,5,
V3 → 18,2, 192/V2 → 18,8, 224–256 → 19,5, 320 → 20,3, V0 → 21,4 (sin filtro desde LAME 3.99); ffmpeg AAC 128 →
17,3, 192 → 19,4, 256 → 21,6 (sin filtro); Apple AAC 128 → 18,6, 192 → 19,7; Opus → 20,1–20,3; Vorbis q3 → 17,3.
SoundCloud, en cambio, recorta su AAC de 256 a ~17 kHz a propósito: un 17 kHz no siempre es un 128.

## Lo que se puede confundir con un engaño

- Masters antiguos, acústicos o clásicos sin casi nada por encima de 16–18 kHz: caen suave, no en escalón,
  pero con poca señal no hay forma de saber. Ahí la respuesta honesta es «no se sabe».
- Pitidos de televisores CRT en 15,6–15,7 kHz.
- Masters filtrados a propósito.

## Lo que no se puede detectar (y por qué no importa mucho)

MP3 V0, AAC 256 o Vorbis q6 convertidos a FLAC no dejan corte. Detectarlos requiere reconstruir la rejilla
de cuantización del códec (Derrien, JAES 2019; FlacCompagnon), caro y solo para AAC y MP3. Pero son
justamente los casos en que la pérdida es casi inaudible: tratarlos como «como un 320» no engaña a nadie.

## WAV, AIFF y FLAC

Son tres envases para lo mismo: muestras sin pérdida. WAV y AIFF no comprimen; FLAC sí, sin perder nada.
Se juzgan igual: un WAV hecho de un MP3 de 128 suena a 128, como el FLAC. Los WAV de 24 bits se leen como
tales (antes el análisis los saltaba).

## Criterio

> **Desde el 2026-12-29 la app ya no dice «suena a»** (ver hito M23, «Solo lo medido»): dice qué es el archivo
> y hasta dónde llegan sus agudos, «AAC 160 · agudos hasta 16,5 kHz, como un MP3 128». El servidor sigue
> calculando `sounds_like` y `reaches_320` como se describe aquí, pero la app solo usa de ellos lo que no es
> deducción: si no se puede saber y si pasó por Opus. Motivo: el AAC 160 antiguo de SoundCloud corta en
> 16,6 kHz y salía «suena a 128», cuando por debajo del corte un AAC suena más limpio que un MP3 128; eso no se
> mide, así que no se dice.

Solo cuenta el sonido, no de dónde viene el archivo: la misma canción, venga de donde venga, se juzga igual.
Y se dice en la escala que el DJ ya conoce, sin adjetivos: **a qué suena**.

- **Suena a FLAC**: sin corte, con agudos hasta el final (~22 kHz), y el archivo es sin pérdida.
- **Suena a 320, 256, 192, 128…**: el bitrate de MP3 cuyo corte coincide con el del tema (tabla de LAME de
  arriba). Un archivo con pérdida sin corte suena a lo que dice (V0, AAC 256).
- **No se puede saber**: menos de 10 s con sonido, o un tema oscuro sin corte.

Reglas:
- **Nunca mejor que lo que dice el archivo**: un MP3 de 192 auténtico suena a 192, aunque no se le vea el
  corte. Y un escalón por debajo no cuenta: las medias de VBR y los codificadores varían eso solas.
- **320 es el listón**: lo que no llega lleva «⚠ no llega a 320», porque es lo que se acepta para pinchar en
  un club. AAC y Opus valen algo más por kbps: un AAC de 256 llega.
- **El hi-res no suma**: un FLAC de 24 bits / 96 kHz auténtico suena a FLAC, igual que un CD. Los CDJ-2000 y
  XDJ-700 no lo aprovechan. Un hi-res falso se cuenta en el detalle («96 kHz, pero no tiene nada más de lo que
  cabe en 44,1»), sin cambiar la frase.
- **El master es aparte**: saturación o mono falso no cambian la frase; van en el detalle, porque ninguna
  otra copia de la canción lo arreglaría (salvo otra edición del disco).
- **Opus convertido: «Suena peor que 320»**. Opus corta en seco en 20,0 kHz a cualquier bitrate; un MP3 320
  a 48 kHz llega a 20,4. A 48 kHz se distinguen; a 44,1 no, porque ahí LAME 320 corta en el mismo sitio. El
  bitrate del Opus no se puede saber después de convertirlo: con Opus de 64 a 256 convertidos a 320, el corte
  es igual y las demás huellas (huecos en los agudos, cuánto se mueven) dependen más de la canción que del
  bitrate. Haría falta reconstruir los bloques internos de Opus y su rejilla de cuantización, como hace
  Derrien con MP3 y AAC; no está publicado para Opus.
- **Lo que no se ve, no se dice**: un Opus convertido a 44,1 kHz suena a 320 para este criterio.

## Fuentes

- Lacroix, Prime, Remy y Derrien, *Lossless Audio Checker* (AES 139, 2015): https://www.aes.org/e-lib/browse.cfm?elib=17972
- Derrien, *Detection of Genuine Lossless Audio Files* (JAES 67(3), 2019): https://aes2.org/publications/elibrary-page/?id=19892
- simpleaudiospectral (tabla de cortes medidos, variabilidad de agudos de LAME): https://github.com/fishingpvalues/simpleaudiospectral
- flaccheck (veredictos y su propia evaluación: 98 % de MP3 y Opus, 55 % de AAC): https://github.com/dasunNimantha/flaccheck
- FlacCompagnon (bits rellenados, hi-res falso, mono falso, saturación): https://github.com/craft-and-code/FlacCompagnon/blob/main/README.md
- Spectro, hi-res falso: https://www.getspectro.app/blog/detect-fake-hi-res-audio
- SoundCloud, su AAC 256 recortado a 17 kHz: https://developers.soundcloud.com/blog/less-is-more-why-soundcloud-low-passes-its-aac-transcodings
- lossyWAV y la marca de bits desperdiciados en FLAC: https://hydrogenaud.io/index.php/topic,55522.0.html
- Opus, ancho de banda completo de 20 kHz: https://wiki.xiph.org/Opus_Recommended_Settings
- Qwen-Music Technical Report (umbrales de 20 y 40 dB para el escalón): https://arxiv.org/pdf/2607.11699
