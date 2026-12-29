# Pinchar con el móvil — Investigación

| | |
|---|---|
| **Estado** | Construido el modo «Pinchar» de la app (§10); lo que queda, en §10 |
| **Actualizado** | 2026-12-28 |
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

**Primera versión de D1 y D2, el 2026-12-26** (sin probar aún con la mesa): modo «Pinchar» aparte, con el
botón del mismo nombre arriba en cada pestaña; en horizontal, a pantalla completa y con sus colores (negro,
magenta para el deck A y violeta para el B). El resto de la app pasa también a negro con magenta y violeta.
Desde el 2026-12-29, a petición del usuario, toda la app y el modo Pinchar van en negro con azul eléctrico
(`#4D7CFF`, primario: lo que actúa y lo elegido; deck A) y rosa (`#FF4FA3`, secundario: lo que marca y distingue;
deck B). Los colores de la onda siguen siendo los medidos en rekordbox.

- **Motor en Kotlin** sobre el `AudioTrack` de baja latencia (`app/.../dj/`): dos decks, EQ de 3 bandas con
  corte total, filtro de un solo mando, faders, crossfader, limitador, y salida «Estéreo», «Cascos izq.» o
  «Cascos dcha.» para el cable divisor. Prefiere sola una tarjeta de sonido USB cuando la hay.
- **La canción se descodifica entera a un archivo de la caché**, mapeado en memoria: salta a cualquier
  sitio al momento y suena desde el principio mientras se prepara el resto. Se guardan las 8 últimas.
- **DDJ-200 entera**: play, cue (como un CDJ), shift+cue al principio, sync (tempo y fase, siguiendo al
  otro deck), plato para scratch y para empujar, shift+plato para buscar, pads = hot cues (uno vacío
  pone el cue en el beat más cercano y se guarda en la canción), cascos, luces. Pide las posiciones de
  faders y mandos al conectarse y después de un reinicio.
- **Por comprobar con la mesa:** el sentido del fader de tempo, y cuánto mueve el plato una vuelta entera
  (supuesto: 720 pasos).

**Dentro de BeatVault, en un módulo aparte**: comparte biblioteca, sesión y análisis, y el motor de audio
no toca nada de lo que ya funciona. 🟡

## 8 bis. Banco de pruebas (2026-12-26)

**Montaje del usuario:** móvil → hub Baseus. USB-A 1: adaptador USB-A a jack hembra (tarjeta de sonido estéreo,
por comprar) → cable divisor de la DDJ-200 → master al Tronsmart Mega (jack-jack) y cascos. USB-A 2: DDJ-200.
Type-C (PD): cargador o batería. El USB-C de datos queda libre.

**Sin depuración por cable mientras el hub está puesto:** el móvil es el anfitrión USB del hub y su USB-C de
datos es una salida hacia aparatos, así que un portátil ahí no ve el móvil. Todo va por depuración inalámbrica.

| Pieza | Para qué |
|---|---|
| Pantalla **Laboratorio DJ** (menú de la cuenta) | Apunta con hora: USB que entra y sale, mensajes MIDI en bruto y su ritmo, salidas de audio con canales y frecuencias, corriente, voltaje, temperatura. Tono por un lado o los dos, clic en cada Play/Cue/pad con la latencia que estima Android, prueba de luces, pasos guiados de E1–E4 |
| `bvault-android/dev/lab.py` | Desde el PC: `pair`, `connect`, `install`, `follow` (registro en directo), `snapshot` (dumpsys de USB, MIDI, audio, batería), `pull`. Guarda en `dev/.local/lab` |
| OboeTester, «Tap to Tone» | Latencia de referencia sin escribir nada; acepta un MIDI USB como disparador [18] |
| Segundo móvil grabando | Latencia real: golpe del botón frente al clic, unas 20 veces |
| Entrada de línea del PC | Con el cable jack-jack: ruido con y sin cargador, separación izquierda/derecha, cortes en una hora de tono |
| rekordbox en el portátil | La misma medida, como referencia de lo que ya vale |

| | Pregunta | Sin el adaptador |
|---|---|---|
| E1 | ¿Ve Android la DDJ-200 como MIDI a través del hub? ¿Carga? ¿Y sin cargador? | ✅ |
| E2 | Corriente con todo puesto; ¿reinicia el hub al quitar el cargador? ¿Se apaga la batería? | ✅ |
| E3 | Latencia: altavoz del móvil, Bluetooth, rekordbox | ✅ |
| E4 | MIDI: ritmo del plato, faders de 14 bits, luces, posiciones al empezar | ✅ |
| E5–E10 | Adaptador junto a la DDJ-200, canales del divisor, latencia por cable, ruido, una hora seguida, cables sueltos, Bluetooth y cascos a la vez | — |

### Resultados de E1 (2026-12-26, Pixel 10a con Android 17, hub Baseus, DDJ-200)

- ✅ Android ve la DDJ-200 como **MIDI USB estándar** a través del hub, sin permisos: «Pioneer DJ Corporation
  DDJ-200», 1 entrada y 1 salida, USB `2b73:002a`, interfaces audio-control + MIDI + HID, sin audio.
- ✅ Aparece en 1–4 s en todos los órdenes probados: DDJ-200 antes o después del hub, hub quitado y puesto, con el
  cargador puesto antes, durante o después, y en los dos USB-A.
- ✅ Enchufar el cargador con la DDJ-200 funcionando **no la desconecta**. El móvil sigue siendo el anfitrión
  USB (`sink:host`) y carga a 2,4–3,1 A.
- ✅ El móvil solo la alimenta: da hasta 900 mA a 5 V y la DDJ-200 pide 500. Consumo de la batería en reposo,
  pantalla encendida: unos 250 mA con el hub solo y unos 600 mA con la DDJ-200.
- ✅ Android declara `android.hardware.audio.pro` y `low_latency`, con bloques de 240 muestras (5 ms a 48 kHz).
- ⚠️ Una vez, la primera conexión de la sesión, la DDJ-200 tuvo corriente pero Android no la vio en 45 s (solo
  parpadeaba Transition FX). No se ha repetido en 7 pruebas más.
- ⚠️ Con la app en segundo plano, Android la congela: 44 s sin apuntar nada. El motor de DJ necesitará un servicio
  en primer plano. Para las pruebas, el laboratorio tiene que estar en pantalla.
- ℹ️ El LED verde que parpadea es el indicador de **MIDI por Bluetooth**: "parpadea: no hay móvil conectado por
  Bluetooth; se apaga: ha reconocido rekordbox por USB" (manual). No dice nada del MIDI por cable.
- ℹ️ Modo demo: tras 10 minutos sin tocar nada, la mesa anima las luces. Se cambia en el modo Utilities
  (SHIFT + PLAY del deck izquierdo al conectar el cable).
- ❌ **Quitar el cargador reinicia la DDJ-200** (3 de 3 veces, 17:31–17:32; el usuario lo ve también en sus luces):
  Android la pierde en el mismo instante y vuelve a tenerla a los 2,7–3 s. Enchufarlo no la corta. Lo más probable:
  sin el cargador, el móvil pasa de recibir corriente a darla y el hub se queda un momento sin ella. Lo que cuelgue
  del hub, también la tarjeta de sonido, se reiniciará igual. Un altavoz Bluetooth no depende del hub.
  Respuesta: la corriente se enchufa antes de empezar y no se quita, con una batería sin apagado automático; la app
  reconecta sola, vuelve a pedir las posiciones de los faders y no para la música si la salida desaparece 3 s.

### Resultados de E4 (2026-12-26): el MIDI de la DDJ-200 en el Pixel

- ✅ **Todos los controles hablan como dice el mapa de Mixxx.** Faders, EQ, filtros, tempo y crossfader son de
  14 bits (dos mensajes, grueso y fino) y recorren 0–127 enteros. Botones: nota con 127 al pulsar y 0 al soltar.
  Dos que faltaban en el mapa de la app: Shift (`90`/`91` nota `3F`) y el botón master de cascos (`96 63`).
- ✅ **El plato manda un mensaje cada ~1 ms** al girarlo rápido (mediana 1 ms, el 95 % en menos de 3–6 ms),
  con pasos de hasta ±9 por mensaje por el lado y ±4 por arriba. Para scratch sobra resolución.
- ✅ **Android entrega cada mensaje en 0,7 ms de mediana** (95 % en menos de 1,6 ms; el peor, 18 ms) desde que lo
  recibe del USB.
- ✅ **«Pedir posiciones» funciona.** La mesa no enseña nada, pero contesta al instante con 29 mensajes: dónde está
  cada fader y cada rueda. Es lo que hay que mandar al conectar y tras cada reinicio. Contesta también con
  `BF 46` y `B6 01`/`21`, que no tienen control físico conocido.
- ✅ **Las luces se encienden y se apagan** mandando el mismo mensaje que el botón (Play, Cue, Sync, cascos, pads).

### Resultados de E3 (2026-12-26): latencia con OboeTester «Tap to Tone»

DDJ-200 por el hub como disparador (Play golpeado con la uña y mantenido 2 s, para que el clic de soltar no
confunda al medidor), pitido por el **altavoz del móvil**, medido con el micro del propio móvil:

- ✅ **min 21 ms · media 23 ms · max 24 ms en 22 pruebas.** El objetivo para Play, Cue y pads era 25 ms y el
  criterio de D0, 40 ms.
- La salida que abre OboeTester: MMAP exclusivo, bloques de 96 muestras (2 ms) y búfer de 192 (4 ms); Android
  estima 6–10 ms de salida. El resto es el altavoz del móvil, con su procesado de protección, y lo que tarda el
  botón en cerrar el contacto después del golpe. Por jack y cascos debería ser menos ❓ (E6).
- Un primer intento salió con media de 342 ms: el medidor tomaba el clic de **soltar** el botón por el pitido.
  Al medir latencias con clics, el botón se mantiene pulsado.
- **Por Bluetooth al Tronsmart Element Mega: min 292 · media 296 · max 299 ms** (4 pruebas; una llamada entrante
  cortó la salida y la medida). Muy estable, así que se puede compensar: retrasar ondas y cabezal ~300 ms para
  que lo visto coincida con lo oído. Lo que no se compensa es el tacto: el plato y los cues responderían 0,3 s tarde.
  Android estima 4–6 ms para esa salida: no cuenta el Bluetooth, así que el retraso hay que medirlo (micro).
- ⚠️ Una llamada entrante se lleva la salida de audio (OboeTester quedó en «Disconn.»). El modo DJ tendrá que
  avisar de «No molestar» y recuperar la salida.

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

## 10. Pinchar con la pantalla sola, con o sin mesa (2026-12-26)

Lo pidió el usuario: poder pinchar con el móvil solo y con la DDJ-200, desde la misma pantalla, que
refleje el estado de la mesa cuando está enchufada y que tenga lo de una mesa completa (beat jump, efectos…).

### Lo que hacen las demás

- **rekordbox para móvil** (iOS y Android): en vertical solo se preparan listas; al girarlo salen los dos
  decks y el mixer. Tiene modo Lite gratis y controla la DDJ-200 por Bluetooth MIDI solo en horizontal
  [19][20]. Con la DDJ-200, rekordbox elige **en pantalla** lo que hacen los pads; la mesa no tiene
  botones de modo [1]. Su Beat Loop va de ¼ a 32 beats, y el mismo pad otra vez lo quita. Shift + pad
  borra un hot cue. Shift + Beat Sync cambia el rango del tempo (±6, ±10, ±16 %, WIDE). Mantener Beat
  Sync lo hace master. Shift + Cue de cascos da el tempo con toques. El botón Transition FX no se usa [1].
- **djay** (Algoriddim): por defecto, vista «Classic» con platos; también tiene vistas Starter y Automix.
  Las herramientas de cada deck van en un desplegable (Neural Mix, FX, Beat Skip), con dos canales de FX
  por deck [21]. Con la DDJ-200, los pads 1–4 hacen bucles de 1 a 8 beats, y con Shift bucles de ⅛ a ½
  mientras se tocan; los pads 5–8 son hot cues [1].
- **WeDJ / edjing / Cross DJ**: el mismo esquema de modos de pad (hot cue, bucle, Pad FX, sampler) que se
  eligen en pantalla [1][22].

### Lo que se hizo, y por qué

- **Una sola pantalla**. La mesa y el dedo mandan las mismas órdenes (`DjInput`). Sin mesa, arriba pone
  «Solo pantalla», sin tono de fallo.
- **Cada deck se dispone como el de la DDJ-200**: Shift, Cue y Play junto a los pads (dos filas de
  cuatro), y Sync encima del fader de tempo en el borde de fuera. La mano que ya sabe dónde están las
  cosas en la mesa las encuentra en la pantalla.
- **Los modos de pad se eligen en pantalla**, como en rekordbox: Cues, Bucle, Salto y FX. Los pads de la
  mesa hacen lo que diga la pantalla, y sus luces muestran el modo: los hot cues puestos, el bucle que
  suena y los pads que se tocan.
  - **Cues**: tocar un pad vacío pone el hot cue en el beat; uno puesto salta a él al momento; Shift lo
    borra. Con Q y el tema sonando, el salto es de beats enteros, el número más cercano al cue, así el beat
    sigue en su sitio: pulsado al principio de un beat cae un poco después del cue; al final, un poco antes,
    y el cue suena en el beat siguiente. Hasta el 2026-12-29 esperaba al beat siguiente para saltar, y se
    notaba como un retraso de hasta medio segundo.
  - **Bucle**: los tamaños de rekordbox, de ¼ a 32 beats. Empieza en el último beat, así lo que suena no
    salta. Otro tamaño cambia la longitud y mantiene el inicio. Shift + pad hace un roll mientras se toca.
  - **Salto**: atrás y adelante por parejas, 1, 4, 16 y 32 beats (un beat, un compás, cuatro y ocho). Si
    hay un bucle, se mueve con el salto.
  - **FX**: se mantiene pulsado, como los Pad FX. Hay eco de ½ y de 1 beat, reverb, flanger, trans de ¼,
    crush, roll de ¼ y freno de plato. El eco y la reverb siguen sonando y se apagan solos al soltar. Roll
    y freno usan *slip*: al soltar, la canción está donde habría estado.
- **CFX**: las ruedas CFX de la mesa (antes solo filtro) hacen lo que se elija encima del mixer, como el
  Sound Color FX de rekordbox: filtro, eco, espacio o crush. Hacia la izquierda suenan más oscuros y hacia
  la derecha más finos.
- **Q** (cuantizar) arriba, encendido de serie.
- **Shift en pantalla**: se queda puesto para una sola pulsación, porque en el móvil no hay una segunda
  mano libre. El Shift de la mesa se ve en la pantalla, con los textos que cambian: Cue pasa a «Inicio»,
  Sync a «Rango» y los hot cues a «borrar».
- **Tempo**: el rango se cambia con Shift + Sync o tocando el «±10 %» bajo Sync; empieza en ±10, como
  Pioneer. El tempo se guarda como velocidad, así que cambiar de rango no lo mueve. Debajo del fader hay
  dos botones de pitch bend (‹ ›, 4 % mientras se tocan) para encajar a oído sin plato.
- **La onda es el plato**: arrastrarla con un dedo hace scratch, como tocar la parte de arriba del plato,
  y con dos dedos hace zoom. El bucle se ve como una franja naranja.
- **Pantalla y mesa a la vez**: si se mueve un fader o una rueda en la pantalla, el de la mesa no cuenta
  hasta que llega a ese punto (*soft takeover*, como Traktor o Mixxx). Mientras, la pantalla marca en
  amarillo dónde está el de la mesa.
- **Una vibración corta** al tocar cualquier botón.
- **PLATO**, quinta pestaña de los pads: un plato de mentira. El centro hace scratch y el borde empuja,
  como el de la mesa; en medio, el BPM y cuántos ms va por delante del otro deck.
- **Tempo fino**: con el dedo quieto 0,7 s sobre el fader de tempo, se mueve diez veces menos y sale una
  lupa con marcas cada 0,05 %.
- **Key lock** en cada deck (KEY, puesto de serie): WSOLA, el tempo cambia sin cambiar el tono.
- **Tonalidad**, calculada en el móvil al cargar el tema y guardada: en Camelot y por nombre, como suena
  (sin key lock, un semitono por cada 6 % aprox.), y en verde si casa con la del otro deck.
- **REC** arriba: graba lo que sale por el master en Música/BeatVault (AAC).

### Lo que queda

- Sampler.
- Dar el tempo con toques (Shift + Cue de cascos).
- Que mantener Sync lo haga master.
- Asignar el botón Transition FX: hay que ver qué mensaje manda.
- Las comprobaciones de siempre con la mesa: hacia dónde va el fader de tempo y cuántos pasos da una
  vuelta del plato.

## 11. Traktor: sus programas y sus controladoras (2026-12-27)

Dos preguntas distintas: si lo analizado en BeatVault sirve para pinchar con **Traktor Pro** en el
portátil, y si las **controladoras de Traktor** valdrían para el modo Pinchar del móvil. Solo
investigado; nada probado con Traktor ni con una controladora suya.

### 11.1 Lo analizado, en Traktor Pro

| BeatVault tiene | Traktor lo guarda en `collection.nml` | ¿Pasa? |
|---|---|---|
| Tempo fijo y primer golpe (`Grid`) | Un tempo por tema y una marca de rejilla (`CUE_V2` de tipo 4, sin número de hot cue) [23][24] | ✅ El mismo modelo: una rejilla fija, como la de BeatVault |
| 8 hot cues con nombre y color | `CUE_V2` con `HOTCUE` 0–7, nombre, inicio y largo en ms; tipos cue, fade, load, grid y loop [23] | ✅ Posición y nombre. ❓ El color |
| Ondas (formato Pioneer) | Traktor hace las suyas al analizar | ➖ No hace falta |
| Tonalidad | `MUSICAL_KEY` | ❌ BeatVault aún no la detecta |

- **No hay importación directa**: Traktor no lee bibliotecas de rekordbox. Se usan conversores
  (dj-data-converter, DJCU, Rekord Buddy, Lexicon) [24][25]. BeatVault podría escribir el
  `collection.nml` él mismo, como ya escribe el `export.pdb` de los CDJ.
- ⚠️ **La trampa de los 26 ms en MP3**: en algunos MP3, rekordbox y Traktor no empiezan a contar
  el tiempo en el mismo punto, y todas las marcas se desplazan lo mismo, unos 26 ms. Los conversores
  lo corrigen, y parece depender de la cabecera del codificador LAME [24][26]. Las rejillas de
  BeatVault están alineadas con las de rekordbox, así que para Traktor habría que aplicar esa
  corrección, y comprobarla con temas reales.
- ❓ **Que Traktor no las pise al analizar**: Traktor deja bloquear la rejilla de un tema. Falta ver
  cómo se escribe ese bloqueo en el NML.
- **OneLibrary**: AlphaTheta, Algoriddim y Native Instruments anunciaron en octubre de 2025 una
  biblioteca común en el USB (cues, rejillas, tempo). Traktor Pro 4 la leerá «en una próxima
  versión», y a finales de 2026 seguía sin salir [27][28]. El formato es el Device Library Plus de
  Pioneer: un SQLite cifrado con una clave común, ya documentado [29]. Cuando Traktor lo lea, el
  mismo USB que BeatVault prepara para los CDJ podría servir en Traktor añadiéndole esa biblioteca.

### 11.2 Las controladoras de Traktor, en el móvil

- La DDJ-200 funciona porque es **MIDI USB estándar**. Las de Traktor hablan por defecto un
  protocolo propio (HID) que solo entiende Traktor.
- **Modo MIDI**: según Native Instruments, lo tienen la S2 MK3, la S3, las X1, la F1, la Z1 y la
  Z1 MK2, la MX2, las S4 MK1 y MK2, la S5 y la S8. **La S4 MK3 no** [30]. ❓ Falta saber si en ese
  modo Android las ve sin drivers, como a la DDJ-200, y si encienden las luces. El Laboratorio DJ
  lo diría en un minuto: apunta lo que entra por USB y por MIDI.
- **Sin modo MIDI**: Android deja hablar USB «en crudo», así que el HID también es posible. Mixxx
  tiene mapas HID de la S2 MK3 y de la S4 MK3 [31][32]. Como con la DDJ-200, sus números se
  pueden leer, pero su código no se puede copiar (GPL).
- **Su tarjeta de sonido**: la S4 MK3 y la Z1 MK2 son tarjetas de audio estándar [31][33]. Podrían
  hacer de salida de master y cascos, sin el adaptador de jack.

## 12. edjing Mix, Cross DJ y SideDeck: solo pinchar (2026-12-27)

Sin la gestión de la música ni el streaming. Salvo SideDeck, que es libre, lo que sigue sale sobre todo
de las páginas de cada marca, es decir, de su publicidad. Ninguna se ha probado en el Pixel.

| | edjing Mix | Cross DJ (Mixvibes) | SideDeck | BeatVault (Pinchar) |
|---|---|---|---|---|
| Decks | 2 | 2 | 2 | 2 |
| Sync | Tempo; de fase no dice [34] | Tempo y fase [35] | Sí; de fase no dice [37] | Tempo y fase, continuo |
| Key lock | No dice | No dice | Sí, de serie [37] | Sí, por deck y de serie |
| Tonalidad | No dice | Análisis en la 5 [36] | Sí, Camelot [37] | Sí, Camelot; calculada en el móvil y en verde si casa |
| Editar rejilla | No dice | Sí (bajar el primer golpe) [35] | Sí, de 1 beat o 5 ms [37] | En el reproductor, no al pinchar |
| Hot cues | Sí; cuántos no dice | Sí; cuántos no dice | En el motor, aún no en pantalla [37] | 8, cuantizados |
| Bucles | De 1/64 a 128 beats [34] | Cuantizados [35] | ½ y ×2 [37] | ¼ a 32, y roll |
| Salto de beats | No dice | No dice | ±4 tocando la onda [37] | ±1, 4, 16, 32 |
| Efectos | Más de 20; el rack entero, de pago [34] | Más de 30 [35][36] | Solo filtro [37] | 8 en pads y 4 en las ruedas |
| Sampler | Sí [34] | Sí, y graba los suyos [35] | No | ❌ |
| Separar voces y batería | Stemz, de pago [34] | En la 5 [36] | No | ❌ |
| Platos | Scratch [34] | Jog en cada deck [35] | No | Pestaña PLATO |
| Cascos aparte | No dice | Split mono [35] | Salida USB de 4 canales a un mixer externo [37] | Estéreo / cascos izq. / dcha., y tarjeta USB |
| Controladoras en Android | La DDJ-200, según Pioneer (2023) [38] | DDJ-SB, WeGO2/3 y U-Mix. La DDJ-200 no consta [39]. Las FLX2 y FLX4 solo en la 5, que en Android es beta [36] | No | DDJ-200 por cable, con luces |
| Grabar la sesión | En HD, de pago [34] | Sí [35] | No dice | Sí, AAC en Música/BeatVault |
| Automix | Sí [34] | Sí [35] | No dice | ❌ |
| Otros | — | Ableton Link [35] | Libre (GPL 3), sin pagos [37] | Ondas al ritmo que suenan, tempo fino |
| Precio | Gratis; lo bueno, por suscripción | Gratis y Pro aparte | Gratis | — |

### Con rekordbox

- **edjing Mix**: no se ha encontrado nada que lea o escriba formatos de rekordbox.
- **Cross DJ**: la versión de escritorio se sincronizaba con rekordbox en 2013–2014 (cues, rejillas y
  listas) [40]. De la app de Android no consta nada.
- **SideDeck**: abre las carpetas que exporta rekordbox, de USB, SD o el móvil, con sus listas, tempo,
  tonalidad y rejilla [37]. De los cues no dice nada. **El USB que BeatVault prepara para los CDJ
  imita ese formato, así que SideDeck podría abrirlo**, salvo la tonalidad, que BeatVault aún no
  escribe. Sin probar.

### Lo que enseñan

- Todas traen lo que a BeatVault le falta: **sampler y automix**. Las de pago, también separar voces y
  batería. Key lock, tonalidad y grabar se añadieron el 2026-12-27.
- Ninguna junta en Android la DDJ-200 por cable con sus luces, la misma pantalla con o sin mesa y la
  rejilla de rekordbox. edjing es la única que dice admitir la DDJ-200.
- SideDeck es la más cercana en espíritu: libre, rejillas de rekordbox y salida a un mixer por USB.
  Pero para pinchar en directo está verde: sin hot cues en pantalla, sin efectos y sin controladoras.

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
18. [OboeTester: Tap to Tone con MIDI USB](https://github.com/google/oboe/blob/main/apps/OboeTester/docs/Usage.md)
19. [rekordbox para móvil](https://rekordbox.com/en/mobile/)
20. [rekordbox app](https://wearecrossfader.co.uk/blog/rekordbox-app/), We Are Crossfader, 2023
21. [Manual de djay para Android: vistas de decks](https://help.algoriddim.com/user-manual/djay-android/getting-started/decks)
22. [Mejores apps de DJ para Android (2026)](https://sekin.in/best-dj-apps-for-android-2026-djay-rekordbox-edjing-mix-and-more/)
23. [Dónde guarda Traktor los hot cues](https://community.native-instruments.com/discussion/7831/where-traktor-stores-hot-cues), foro de Native Instruments
24. [dj-data-converter](https://github.com/digital-dj-tools/dj-data-converter): rekordbox ↔ Traktor, con la corrección de 26 ms
25. [Conversores de colecciones de DJ](https://dj-kb.readthedocs.io/dj_collection_converters/), dj-kb
26. [Mixxx: cómo guarda Traktor los cues](https://github.com/mixxxdj/mixxx/wiki/Traktor%20cue%20storage%20format)
27. [Las marcas de DJ lanzan OneLibrary](https://rekordbox.com/en/2025/10/dj-brands-unite-to-launch-onelibrary/), rekordbox, 2025
28. [OneLibrary: djay y Traktor con USBs de rekordbox](https://www.digitaldjtips.com/onelibrary/), Digital DJ Tips
29. [Formato Device Library Plus](https://pyrekordbox.readthedocs.io/en/latest/formats/devicelib_plus.html), pyrekordbox
30. [Native Instruments: pasar la controladora a modo MIDI](https://support.native-instruments.com/support/solutions/articles/69000880031-native-instruments-switching-your-controller-to-midi-mode)
31. [Mixxx: Traktor Kontrol S4 MK3](https://manual.mixxx.org/2.6/gl/hardware/controllers/native_instruments_traktor_kontrol_s4_mk3)
32. [Mixxx: Traktor Kontrol S2 MK3](https://github.com/mixxxdj/mixxx/wiki/Native-Instruments-Traktor-Kontrol-S2-Mk3)
33. [Traktor Z1](https://www.native-instruments.com/en/products/traktor/dj-controllers/traktor-z1/), Native Instruments
34. [edjing: apps con stems, automix y hot cues (2026)](https://edjing.com/guides/best-dj-apps-pro-features), edjing
35. [Cross DJ](https://crossdj.net/), Mixvibes
36. [Mixvibes anuncia Cross DJ 5](https://www.digitaldjtips.com/mixvibes-announces-cross-dj-5-with-cross-platform-rebuild-stem-separation/), Digital DJ Tips, 2025
37. [SideDeck](https://github.com/manueljpy/SideDeck) y su [ficha en F-Droid](https://f-droid.org/en/packages/es.manifold.sidedeck/)
38. [DDJ-200: apps compatibles](https://www.pioneerdj.com/en/product/features/controller/ddj-200-compatible-streaming/), Pioneer DJ
39. [Cross DJ para Android y las controladoras de Pioneer](https://www.digitaldjtips.com/cross-dj-android-now-works-pioneer-controllers/), Digital DJ Tips; y [la WeGO3](https://www.digitaldjtips.com/cross-dj-now-supports-ddj-wego3-adds-deck-colours/)
40. [Cross DJ se sincroniza con rekordbox](https://djtechtools.com/2013/10/07/cross-dj-now-syncs-to-rekordbox/), DJ TechTools, 2013
