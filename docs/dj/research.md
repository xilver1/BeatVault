# Pinchar con el móvil — Investigación

| | |
|---|---|
| **Estado** | Investigación. Nada construido ni decidido todavía |
| **Actualizado** | 2026-12-17 |
| **Idea** | Que BeatVault, además de gestionar la música, sea el programa con el que se pincha: móvil + controladora, sin ordenador |
| **Equipo de prueba** | Pioneer DDJ-200 y Pixel 10a (USB-C 3.2, Tensor G4, 8 GB, Android 16) ✅ [11] |
| **Decidido** | **Controladora por cable.** El sonido, por cable o, desde el 2026-12-17, también por un altavoz Bluetooth para pinchar con amigos sin cargar material (ver 2.3) |

**Cómo leerlo.** ✅ comprobado en una fuente o midiendo · 🟡 razonable, sin comprobar · ❓ hay que medirlo.

## 1. Conclusión

**Es viable, y con menos ingeniería inversa de la que parece.** rekordbox no hay que imitarlo: la
controladora habla MIDI, que es un estándar, y sus mensajes ya están publicados. Lo difícil es el
motor de audio, y ahí lo único que puede tumbar la idea es **la latencia de tu móvil**.

- El Pixel 10a tiene **un solo puerto** y hacen falta tres cosas a la vez: controladora, sonido y
  corriente. Por cable, **el hub USB-C con entrada de carga es la pieza central**.
- La DDJ-200 **no tiene salida de audio**. El sonido sale del móvil. Escuchar la siguiente canción por
  los cascos en estéreo exige una tarjeta de sonido USB de cuatro canales.
- Ya existen apps así, también una libre. La ventaja de BeatVault no sería mezclar mejor, sino que **tu
  biblioteca, ya descargada, ordenada y analizada, esté ahí**.

**Recomendación:** antes de diseñar nada, una prueba de dos o tres días (D0) que mida la latencia en el
Pixel 10a y confirme que el hub aguanta todo a la vez. Si sale mal, se ahorran meses.

## 2. Conexión física

### 2.1 La DDJ-200

| | |
|---|---|
| Alimentación | ✅ 5 V y 500 mA por su puerto USB: cargador o batería **sin ahorro de energía**, que la apagaría [1] |
| Control | ✅ USB; rekordbox para Android la admite así, por cable [2] |
| Audio | ✅ Ninguno: "el sonido sale del dispositivo móvil" [2] |
| Cascos | ✅ Con el cable divisor incluido, altavoz y cascos, **los dos en mono** [1] |

### 2.2 Montajes por cable

```
                        ┌── DDJ-200 (control, y se alimenta de aquí)
 Pixel 10a ── hub USB-C ┼── sonido: adaptador de jack o tarjeta de 4 salidas
                        └── cargador o batería
```

| | Montaje | Master | Cascos | Qué hace falta |
|---|---|---|---|---|
| **A** | Solo la DDJ-200 al móvil, sonido por el altavoz del móvil | Móvil | No | Adaptador USB-C. **Basta para D0 y D1** |
| **B** | Hub + adaptador de jack + cable divisor de la DDJ-200 | Mono | Mono | Hub con carga, adaptador de jack USB |
| **C** | Hub + tarjeta USB de 4 salidas | Estéreo | Estéreo | Hub con carga, tarjeta de 4 salidas. **El objetivo** |
| **D** | Controladora con tarjeta integrada (p. ej. DDJ-FLX4) | Estéreo | Estéreo | Esa controladora: un cable menos y sin tarjeta aparte |

**Hub (2026-12-17): Baseus Metal Gleam 7 en 1, WKWG020113.** Según las tiendas: 2 USB-A 3.0, un USB-C de datos,
un USB-C de carga (PD, hasta 100 W), HDMI y lectores SD y microSD [15]. Con el móvil ya carga y lee un pendrive a
la vez ✅. Reparto propuesto: DDJ-200 en un USB-A; sonido por el USB-C de datos (adaptador a jack) o el otro USB-A
(tarjeta); batería o cargador en el PD.

🟡 En muchos hubs, enchufar o quitar la corriente reinicia un instante todo lo conectado. La app tendría que
reconectar la DDJ-200 y el sonido sola, sin parar la música, y lo prudente es enchufar la batería antes de empezar.

### 2.3 Sonido para pinchar con amigos (2026-12-17)

| Salida | Cómo | Latencia | Para qué vale |
|---|---|---|---|
| Altavoz Bluetooth | El del móvil, sin cables | ❓ 150–300 ms y puede variar durante la sesión [16] | Mezclar con sync y mirando las ondas. **No** para scratch ni para cuadrar de oído con cascos sin corrección |
| Altavoces con RCA | Adaptador USB-C a jack + cable jack a 2 RCA (unos 15 €) | La de USB, pocos ms | Todo |
| Lo mismo + cable divisor de la DDJ-200 | Master mono por RCA y cascos mono | La de USB | Preparar la siguiente por cascos sin tarjeta de 4 salidas |
| HDMI del hub | A una tele o receptor; el Pixel 10a saca imagen y sonido por USB-C [17] | ❓ | Si el sitio tiene equipo con HDMI |

**Con Bluetooth, lo que la app tendría que hacer:** medir el retraso del altavoz (por ejemplo con el micrófono)
y retrasar lo que se ve (ondas, cabezal) lo mismo, para que lo visto y lo oído coincidan. Si además hay cascos
por cable, retrasar los cascos lo mismo. ❓ Si Android deja sacar a la vez el master por Bluetooth y los cascos
por USB desde una misma app hay que probarlo.

**Corriente sin enchufe:** el móvil alimenta la DDJ-200 (500 mA como mucho) por el hub. 🟡 A ojo, móvil con la
pantalla encendida, dos decks y la DDJ-200 gastan 5–6 W: unas 3 horas con la batería llena. Con una batería
externa en el PD del hub, carga todo. Que no tenga apagado automático [1].

El Pixel 10a no lleva salida de jack entre sus puertos [11], así que el sonido bueno siempre sale por
USB. ❓ **Que cargue, controle y suene a la vez por un mismo hub no está confirmado para este móvil**, y en
otros Pixel hay adaptadores que fallan [12]. Hay que probarlo con el hub concreto. Que el sonido se pare al
conectar o soltar el cargador también está visto en un Pixel antiguo [13].

🟡 Corriente: la DDJ-200 pide 500 mA, más la tarjeta. Sin cargador, todo sale de la batería del móvil.

## 3. Control: MIDI

- Android trae MIDI por USB ✅ [3]. La app pide permiso una vez y recibe los mensajes.
- Los mensajes de la DDJ-200 están en la configuración que publica Mixxx ✅ [4]. Un resumen:

| Control | Mensaje (deck 1 / deck 2) |
|---|---|
| Play · Cue | `90`/`91` nota `0B` · `0C` |
| Sync | `90`/`91` nota `58` |
| Plato: tocar · girar | `90`/`91` nota `36` · `B0`/`B1` control `22` (arriba), `21` (lado); 64 es quieto |
| Tempo (14 bits) | `B0`/`B1` controles `00` + `20` |
| Volumen (14 bits) | `B0`/`B1` controles `13` + `33` |
| Agudos · medios · graves | `B0`/`B1` controles `07` · `0B` · `0F` |
| Filtro | `B6` controles `17` / `18` |
| Crossfader (14 bits) | `B6` controles `1F` + `3F` |
| Pads 1–8 | `97`/`99` notas `00`–`07`; con shift, `98`/`9A` |
| Cascos | `90`/`91` nota `54` |

  Las luces se encienden mandando el mismo mensaje de vuelta. Y un mensaje de sistema hace que la
  controladora diga en qué posición está cada fader al conectar.
- Se usan los números, que son datos, y no el código de Mixxx: es GPL y obligaría a toda la app.
- Los controles irían en un **archivo por controladora**, para añadir otras sin tocar el código.
- Bluetooth queda descartado. Además de la decisión, hay casos documentados, antiguos, de 48 ms entre
  envíos en Android [5]: inservible para scratch.

## 4. Audio

### 4.1 Por qué no sirve el reproductor de ahora

Media3 está hecho para escuchar: carga con margen y no tiene prisa en responder. Aquí hay
que mezclar dos canciones muestra a muestra y responder al instante. Hace falta un motor propio en
código nativo. El reproductor actual se queda para la biblioteca.

### 4.2 Propuesta

```
 DDJ-200 ──MIDI──▶ órdenes ─┐
 Pantalla ──toques─────────▶│ cola sin bloqueos
                            ▼
 archivo ─▶ descodificar ─▶ deck 1 ─▶ tempo ─▶ EQ ─▶ filtro ─▶ fader ─┐
            a memoria       deck 2 ─▶ tempo ─▶ EQ ─▶ filtro ─▶ fader ─┴▶ crossfader ─▶ master 1-2
                               └───────── antes del fader ──────────────▶ cascos 3-4
```

| Pieza | Propuesta | Por qué |
|---|---|---|
| Salida | [Oboe](https://github.com/google/oboe), de Google | ✅ Apache 2.0. Es la vía de baja latencia de Android y trae una app de DJ de ejemplo |
| Motor | Rust con una capa fina en C++ para Oboe 🟡 | Es el lenguaje del servidor, sin recolector de basura, y se prueba en el PC sin móvil |
| Canción | Descodificada entera a memoria antes de poder sonar | Saltar a un cue o hacer scratch tiene que ser inmediato. 6 minutos en 16 bits son unos 64 MB |
| Cambiar el tempo sin cambiar el tono | [Signalsmith Stretch](https://github.com/Signalsmith-Audio/signalsmith-stretch) | ✅ MIT. Rubber Band es GPL o de pago |
| Scratch | Cambiar la velocidad directamente, con su cambio de tono | Es como suena un vinilo, y cuesta muy poco |

**La regla de la que depende todo:** el hilo que genera el sonido no puede esperar nunca. Ni pedir
memoria, ni leer del disco, ni bloquearse. Un retraso de milisegundos es un corte en plena sesión.

### 4.3 Cuánta latencia es aceptable

| Acción | Objetivo propuesto, del dedo al sonido |
|---|---|
| Faders, EQ, filtro | 50 ms |
| Play, cue, pads | 25 ms |
| Scratch | 15 ms |

Google midió de media 39 ms de ida y vuelta (entrada + salida) en móviles populares en 2021, y 20 ms con
todo bien configurado ✅ [6][7]. Aquí solo cuenta la salida, que es menos. **Varía muchísimo entre
modelos**, así que el único número que vale es el del Pixel 10a con la tarjeta puesta: el USB añade el
suyo. ❓

### 4.4 Master y cascos por separado

Android entiende las tarjetas USB de más de dos canales y deja a la app decidir qué es cada uno ✅ [8].
Cuatro canales en **una sola** tarjeta: con dos tarjetas distintas, cada una lleva su reloj y se
separarían. ❓ Qué tarjetas de 4 salidas van bien en el Pixel 10a hay que probarlo. Hay al menos una app
que ya saca un deck por cada par de canales ✅ [9].

## 5. Qué habría que imitar de rekordbox

| | ¿Ingeniería inversa? |
|---|---|
| Hablar con la controladora | No: MIDI, ya documentado |
| Tempo, beatgrid y ondas | **Ya hecha**, el 2026-12-13, con tus propios análisis de rekordbox ([técnico §19](../android/technical-design.md#19-hallazgos-colaterales-en-el-código-actual)) |
| Cue points | Solo el formato de archivo, para llevarlos al CDJ. Es M19 |
| Sync | No: con dos rejillas buenas es aritmética |
| Biblioteca de rekordbox | No hace falta: la biblioteca es BeatVault |
| Efectos | No: son técnicas conocidas |
| Conectarse a CDJ por red (Pro DJ Link) | Sí, y mucha. Fuera |

**La calidad del sync es la del beatgrid.** Con el análisis nuevo, de 129 canciones tuyas, 99 tienen la
rejilla a menos de 25 ms de la de rekordbox de principio a fin; antes eran 4 de 124. El resto está
medio beat fuera o tiene un tempo irregular, y se arregla a mano en el editor de M20. Por eso **M19 y
M20 van antes**: son lo mismo que necesita esto.

## 6. Lo que ya hay

| App | Qué | Qué enseña |
|---|---|---|
| rekordbox para Android | ✅ Admite DDJ-200, FLX2, FLX4 y GRV6 [2]. 🟡 Su ayuda en Android describe la DDJ-200 solo por Bluetooth y dice que la versión 4 no admite conexión por cable [2][14] | Que tu equipo puede. **No sirve de referencia por cable**: D0 mide con una prueba propia |
| SideDeck | ✅ Libre (GPL 3), en F-Droid. Dos decks, EQ, sync, biblioteca de servidor Subsonic, salida por cuatro canales [9] | Es lo más parecido a esta idea. Probarla antes de escribir nada |
| Mixxx | ✅ Libre (GPL 2), de escritorio. Con trabajo en marcha para Android, sin versión publicada [10] | Cómo se comporta un DJ software de verdad |

GPL significa que se puede mirar y usar, pero no copiar su código en BeatVault sin publicar BeatVault
entero con esa licencia.

## 7. Riesgos

| Riesgo | Cómo se sabe pronto |
|---|---|
| El Pixel 10a tiene demasiada latencia | D0 |
| El hub no aguanta control, sonido y carga a la vez | D0, en cuanto haya hub. Plan B: controladora con tarjeta integrada |
| El móvil se calienta y baja el ritmo a la media hora | D1: una hora seguida con dos decks y la pantalla encendida |
| Android corta el sonido: llamada, notificación, ahorro de batería | D1. No molestar, servicio en primer plano y aviso previo |
| Se suelta un cable o se acaba la batería en plena sesión | D3. Seguir por el altavoz sin parar la música |
| Come el tiempo de todo lo demás | Fases pequeñas, cada una útil sola, y parar en cualquiera |

## 8. Plan

| | Contenido | Se sigue si… |
|---|---|---|
| **D0** | **Medir.** App mínima: un sonido al pulsar Play en la DDJ-200, por cable. Se graban con otro micrófono el golpe del botón y el sonido, y se mide la diferencia. Lo mismo con rekordbox para Android como referencia. Después, por el hub y cargando | Play a menos de 40 ms |
| **D1** | **Un deck.** Cargar de la biblioteca, play, cue, tempo y plato, con la onda en movimiento | Una hora sin un solo corte |
| **D2** | **Dos decks.** Volumen, EQ, filtro, crossfader, pads y sync, con la DDJ-200 entera | Mezclas dos canciones tuyas y suena bien |
| **D3** | **Cascos.** Cable divisor primero y tarjeta de 4 canales después; resistir cables sueltos | Una sesión preparada de oído |
| **D4** | **Directo.** Preparar la música en local, grabar la sesión, loops y efectos | — |

**Dónde encaja:** D0 es corto y se puede hacer ya. D1 en adelante, después de M19 y M20, porque comparten
la onda ampliada, los cue points y la rejilla.

**Dentro de BeatVault, en un módulo aparte**: comparte biblioteca, sesión y análisis, y el motor de audio
no toca nada de lo que ya funciona. 🟡

## 9. Lo que falta por saber

1. ✅ Hub con carga: lo tienes (2026-12-17). Falta su modelo o una foto de los puertos: cuál USB-C es solo
   carga y cuál lleva datos.
2. **Prueba física, sin instalar nada**: DDJ-200 en un USB-A del hub, cargador en el hub y el hub en el
   móvil. ¿Se encienden las luces de la DDJ-200?, ¿el móvil sigue cargando?, ¿y sin el cargador?
3. **Ver lo que ve Android** mientras el hub ocupa el único puerto: depuración inalámbrica, para leer por
   Wi-Fi si aparece la DDJ-200 como MIDI, qué salidas de audio hay y si carga.
4. **Sonido**: ¿adaptador de USB-C a jack, tarjeta de sonido USB (¿cuántas salidas?) o altavoz con jack?
5. **Medir la latencia**: otro móvil que grabe en vídeo el golpe del botón y el sonido.
6. ¿Para qué lo quieres primero: practicar en casa o pinchar ante gente? Lo segundo exige D3 entero.

## Fuentes

1. [Manual de la DDJ-200](https://richersounds.com/content/product_files/DDJ_200_manual_EN.pdf), conexiones en Android
2. [rekordbox: conectar equipos en Android](https://rekordbox.com/en/support/faq/connecting-to-dj-units-android/)
3. [Android: paquete `android.media.midi`](https://developer.android.com/reference/android/media/midi/package-summary)
4. [Mixxx: controles de la DDJ-200](https://github.com/mixxxdj/mixxx/blob/main/res/controllers/Pioneer%20DDJ-200.midi.xml)
5. [Intervalo de conexión de MIDI por Bluetooth](https://groups.google.com/g/android-midi/c/awtanDwxaCQ/m/7mkT2BojBgAJ), foro de Android MIDI, 2015–2017
6. [Latencia de audio en Android, 2021](https://android-developers.googleblog.com/2021/03/an-update-on-androids-audio-latency.html)
7. [Oboe: audio de baja latencia](https://developer.android.com/games/sdk/oboe/low-latency-audio)
8. [Android: audio digital por USB](https://source.android.com/docs/core/audio/usb)
9. [SideDeck en F-Droid](https://f-droid.org/en/packages/es.manifold.sidedeck/)
10. [Mixxx](https://github.com/mixxxdj/mixxx) y su [petición de Android](https://bugs.launchpad.net/mixxx/+bug/1427024)
11. [Pixel 10a: especificaciones](https://store.google.com/us/product/pixel_10a_specs?hl=en-US)
12. [Adaptadores USB-C en varios Pixel](https://discuss.grapheneos.org/d/99-usb-c-to-jack-dac-compatibility-list/34), foro de GrapheneOS
13. [Adaptador de audio con carga en un Pixel 3](https://9to5google.com/2018/10/09/moshi-made-for-google-audio-adapter/), 2018
14. [rekordbox: preguntas sobre Android](https://rekordbox.com/en/support/faq/android/)
15. [Baseus WKWG020113, puertos](https://didi.ua/en/baseus-metal-gleam-series-7-in-1-multifunctional-type-c-hub-gray-wkwg020113/p167324/)
16. [Latencia Bluetooth en Android](https://www.soundguys.com/android-bluetooth-latency-22732/), SoundGuys
17. [Modo escritorio del Pixel 10a por USB-C y hub](https://www.tomsguide.com/phones/google-pixel-phones/forget-samsung-dex-i-tried-desktop-mode-on-the-cheap-pixel-10a-and-its-just-as-good), Tom's Guide
