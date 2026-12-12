# BeatVault Android — Plan de diseño visual

| | |
|---|---|
| **Estado** | La app usa el tema provisional (oscuro, acento ámbar) con los tokens y componentes `Bv*` de este plan. El diseño definitivo está pendiente, y las decisiones V1–V8 siguen siendo las propuestas por defecto |
| **Actualizado** | 2026-12-12 |
| **Relación** | Complementa el [documento técnico](technical-design.md). El técnico define *qué* hace cada pantalla (§13.4); este define *cómo* llegar a su aspecto final sin bloquear el desarrollo. |

---

## 1. Idea central: desarrollar ya, diseñar en paralelo

El desarrollo arranca con un **tema provisional** (Material 3 base, oscuro) y una **capa de
tokens propia**. Las pantallas nunca usan colores, tamaños ni tipografías sueltos: siempre pasan
por los tokens y por componentes propios. Cuando el diseño definitivo esté listo, se cambian
los valores de los tokens y los componentes, y **las pantallas no se tocan**.

```
Pantallas (features)        ← solo usan componentes Bv* y tokens
    │
Componentes Bv*             ← TrackRow, PlaylistCard, ProgressCard, UsbPlanSection…
    │
Tokens BvTheme              ← color, tipografía, forma, espaciado, movimiento
    │
MaterialTheme (M3)          ← base técnica, nunca se usa directamente desde una pantalla
```

## 2. Contexto de uso que condiciona el diseño

El diseño se debe juzgar contra estas situaciones reales, no en abstracto:

| Situación | Implicación visual |
|-----------|--------------------|
| Preparar un set en casa, con calma | Densidad alta en biblioteca y playlists; edición cómoda |
| **En la cabina / el club**: poca luz, prisa, una mano, el USB enchufado al móvil | Tema **oscuro por defecto**, alto contraste, objetivos táctiles grandes en el flujo de exportación, estado del USB legible de un vistazo |
| Fuera de casa por Tailscale, con red mala | Estados de conexión y de "trabajando en segundo plano" claros y sin alarmismo |
| Escuchar en el móvil (streaming) | Mini-player siempre visible; pantalla de reproducción con forma de onda |

## 3. Decisiones que tienes que tomar

Las respuestas definen los tokens. Cada pregunta lleva una propuesta por defecto para no frenar.

| # | Pregunta | Propuesta por defecto |
|---|----------|-----------------------|
| V1 | ¿Hay logo o identidad (nombre, símbolo, color de marca)? | Logotipo tipográfico provisional "BeatVault" + un icono simple (bóveda/círculo con una onda). Se encarga o se diseña en la fase 4. |
| V2 | ¿Solo tema oscuro, o oscuro + claro? | **Oscuro primero**; claro en una fase posterior, con los mismos tokens. |
| V3 | Color de acento principal | Un único acento saturado y cálido (ámbar o naranja), legible sobre fondo casi negro. Se evita el azul y el rojo, que se reservan para estados. |
| V4 | ¿Color dinámico de Android 12+ (Material You)? | **No**: la identidad debe ser estable entre dispositivos. |
| V5 | Tipografía | Una sans-serif con cifras tabulares para BPM, duraciones y tamaños (por ejemplo **Inter** o **IBM Plex Sans**), empaquetada en el APK. |
| V6 | Iconografía | **Material Symbols Rounded** (coherente con M3 y con licencia abierta). |
| V7 | Nivel de animación | Sobrio: transiciones de navegación estándar y progreso animado; nada decorativo. |
| V8 | Herramienta de diseño | **Figma** (o **Penpot** si se prefiere open source), con **Material Theme Builder** para generar la paleta base. |

## 4. Tokens

### 4.1 Color

Además de los roles de Material 3 (`primary`, `surface`, `onSurface`…), BeatVault necesita
roles semánticos propios. Se definen como `BvColors`, expuestos con un `CompositionLocal`:

| Token | Uso |
|-------|-----|
| `status.analyzed` / `status.pending` / `status.running` / `status.failed` | Estado de análisis de cada pista (chip y punto en la lista) |
| `usb.present` / `usb.toAdd` / `usb.toUpdate` / `usb.orphan` | Grupos del plan de exportación (§10.5 del técnico) |
| `transfer.progress` / `transfer.track` | Barras de progreso |
| `waveform.low` / `waveform.mid` / `waveform.high` / `waveform.played` | Forma de onda del reproductor (**paleta propia**: no imitar los colores de rekordbox ni de los CDJ) |
| `connection.ok` / `connection.degraded` / `connection.offline` | Indicador de conexión al servidor |

Regla: **ningún estado se comunica solo con color** (accesibilidad). Siempre va acompañado de un
icono o un texto.

### 4.2 Tipografía

Escala M3 (`display` → `label`) con una sola familia y dos extras:

- `numeric` — cifras tabulares, para BPM, duración, tamaños y porcentajes, de modo que los
  números no "bailen" al actualizarse.
- `mono` — solo para datos técnicos (hash, rutas del USB) en pantallas de detalle o depuración.

### 4.3 Forma, espaciado, elevación y movimiento

- Espaciado en una escala de 4 dp: `xs 4`, `s 8`, `m 12`, `l 16`, `xl 24`, `xxl 32`.
- Forma: M3 por defecto (esquinas medias); se decide en el diseño.
- Objetivo táctil mínimo de **48 dp**; **56 dp** en las acciones del flujo de exportación.
- Movimiento: duraciones `short 150 ms`, `medium 300 ms`; se respeta "Quitar animaciones" del
  sistema.

## 5. Componentes propios (catálogo inicial)

Se construyen en la fase 1 con el tema provisional y se rediseñan en la fase 4. Cada uno tiene
`@Preview` en sus estados (cargando, vacío, error, largo, fuentes grandes).

| Componente | Notas |
|------------|-------|
| `BvTrackRow` | Título, BPM, duración, formato, chip de estado, indicador de "descargada"; selección múltiple |
| `BvPlaylistCard` | Nombre, nº de pistas, duración total, cuántas sin analizar |
| `BvStatusChip` | Analizada / pendiente / analizando / fallida |
| `BvProgressCard` | Trabajo en curso: título, fase, barra, bytes o pistas, cancelar |
| `BvUsbHeader` | Nombre del USB, espacio usado y libre, propietario (`state.json`) |
| `BvUsbPlanSection` | Grupo del plan (ya está / añadir / actualizar / huérfanos) desplegable, con totales |
| `BvSpaceBar` | Barra de espacio: ocupado ahora + a añadir − a borrar |
| `BvMiniPlayer` / `BvPlayerScreen` | Con la forma de onda (fase 4) |
| `BvConnectionBanner` | Sin conexión / reconectando / Tailscale inactivo |
| `BvEmptyState`, `BvErrorState` | Ilustración o icono, mensaje y acción |

## 6. Pantallas: qué debe transmitir cada una

Ordenadas por prioridad de diseño (la primera es la que más importa visualmente):

1. **Exportar al USB** — confianza. Qué hay, qué se añade, si cabe y cuánto falta. Es la pantalla
   que se usa con prisa en el club: jerarquía muy clara y un único botón principal.
2. **Actividad** — progreso fiel y honesto. Barras que no retroceden ni se congelan, y errores
   accionables ("Reintentar").
3. **Biblioteca** — densidad y velocidad. Buscar y escanear cientos de pistas; el BPM, siempre
   visible.
4. **Detalle de playlist** — preparar un set: totales, pistas sin analizar y acciones (analizar,
   exportar, descargar).
5. **Reproductor** — escucha rápida para decidir si una pista entra en el set.
6. **Ingestar** — buscar en YouTube con miniaturas, y subir ficheros.
7. **Bienvenida / login / ajustes** — funcionales, sin esfuerzo visual especial.

## 7. Proceso y entregables

| Paso | Entregable | Cuándo |
|------|-----------|--------|
| 1 | Respuestas a V1–V8 | Antes o durante la fase 1 |
| 2 | Moodboard (referencias de apps de música y DJ, **sin copiar** ninguna identidad concreta) | Fase 1 |
| 3 | Paleta y tipografía → `BvTheme` real (sustituye al provisional) | Fase 2 |
| 4 | Wireframes en baja fidelidad de las pantallas 1–4 | Fase 2, en paralelo al desarrollo del export |
| 5 | Alta fidelidad de las pantallas 1–6 y del catálogo de componentes | Fase 3 |
| 6 | Icono de la app (adaptativo, con variante monocroma para Android 13+) y splash | Fase 4 |
| 7 | Aplicación al código (tokens + componentes) y revisión con capturas de los `@Preview` | Fase 4 |

## 8. Accesibilidad (requisitos, no opcionales)

- Contraste AA: 4,5:1 en texto normal y 3:1 en texto grande y elementos gráficos.
- Todo funciona con el tamaño de fuente del sistema al 200 %.
- `contentDescription` en iconos accionables; TalkBack recorre el plan del USB en orden lógico.
- Ningún estado se comunica solo con color (§4.1).
