<p align="center">
  <img src="docs/logo.svg" width="180" alt="Mascota de Chinchulines Core: la cabeza de un robotito sonriente">
</p>

<h1 align="center">Chinchulines Core</h1>

<p align="center">
  Mod de Fabric con las funciones propias del servidor de Minecraft <strong>Chinchulines Adventure</strong>.
</p>

<p align="center">
  <img src="https://img.shields.io/badge/versi%C3%B3n-0.4.0-informational?style=flat-square" alt="Versión 0.4.0">
  <img src="https://img.shields.io/badge/Minecraft-1.21.1-62B47A?style=flat-square" alt="Minecraft 1.21.1">
  <img src="https://img.shields.io/badge/Fabric-0.20.1-DBD0B4?style=flat-square" alt="Fabric Loader 0.20.1">
  <img src="https://img.shields.io/badge/Java-21-E76F00?style=flat-square" alt="Java 21">
  <img src="https://img.shields.io/badge/licencia-MIT-blue?style=flat-square" alt="Licencia MIT">
</p>

> [!NOTE]
> **Proyecto personal.** Chinchulines Core es para uso personal: corre en nuestro homeserver, en
> *Chinchulines Adventure*, un servidor de Minecraft con mods en el que solo jugamos mi novia y yo.
> No está pensado como mod de propósito general ni para otros servidores, y no se ofrece soporte.
> El código está disponible bajo licencia MIT por si a alguien le sirve de referencia.

## Índice

- [Acerca del proyecto](#acerca-del-proyecto)
- [Características](#características)
- [Stack tecnológico](#stack-tecnológico)
- [Requisitos](#requisitos)
- [Instalación](#instalación)
- [Comandos](#comandos)
- [Configuración](#configuración)
- [Desarrollo](#desarrollo)
- [Agregar una feature nueva](#agregar-una-feature-nueva)
- [Licencia](#licencia)

## Acerca del proyecto

Chinchulines Core reúne en un solo mod las funciones a medida del servidor: bienvenidas,
formato de chat, panel lateral, MOTD, apagado programado, integración con Twitch y lo que se
vaya sumando. Cada función es una *feature* independiente con su propio archivo de
configuración, que se activa, desactiva y recarga sin reiniciar el servidor.

Por ahora todo funciona **solo en el servidor**: los jugadores no necesitan instalar el mod.

## Características

- **Bienvenida** (`welcome`): title, subtitle, anuncio en el chat, sonidos y una espiral de
  partículas al conectarse. Distingue el primer ingreso de los reingresos.
- **Chat** (`chat`): formato propio, menciones con `@` (con sonido y aviso en la actionbar),
  markdown, links clicables y emoticones `:nombre:`. Mensajes de entrada, salida y muerte
  personalizables.
- **Apagado programado** (`shutdown`): cuenta regresiva con avisos por chat y title, cancelable,
  y mensaje de desconexión propio.
- **Lista de jugadores** (`tablist`): header y footer con formato y placeholders, actualizados
  cada cierto tiempo.
- **MOTD** (`motd`): mensaje de la lista de servidores con segunda línea aleatoria y centrado
  automático.
- **Panel lateral** (`panel`): barra lateral por jugador con el día del mundo, muertes, tiempo de
  juego y la estación de Serene Seasons.
- **Twitch** (`twitch`): puente en los dos sentidos entre el chat de un canal de Twitch y el del
  servidor, con alertas en pantalla de follows, subs, raids y bits.
- **Gestión central**: cada feature se activa o desactiva en `core.json`, y
  `/chinchulines reload` recarga toda la configuración. Si un archivo tiene errores, se avisa y se
  conserva la configuración anterior.

## Stack tecnológico

| Componente | Versión |
|---|---|
| Minecraft | 1.21.1 |
| Fabric Loader | 0.20.1 |
| Fabric API | 0.116.18+1.21.1 |
| Fabric Loom (`fabric-loom-remap`) | 1.19 |
| Gradle (wrapper) | 9.8.2 |
| Java | 21 para compilar el mod · 25+ para ejecutar Gradle |
| Mappings | Oficiales de Mojang |
| [Placeholder API](https://placeholders.pb4.eu/) | 2.4.2+1.21 (obligatoria) |
| [Serene Seasons](https://www.curseforge.com/minecraft/mc-mods/serene-seasons) | Opcional, se carga por reflexión |

Además:

- **Mixin** para reemplazar el MOTD del servidor (`MinecraftServerMixin`).
- **Gson** para leer, completar y validar los archivos de configuración.
- **`java.net.http`** (`HttpClient` y `WebSocket`) para Twitch: chat y alertas por EventSub
  (WebSocket), publicación por la API Helix e inicio de sesión con OAuth Device Code Flow.
  Sin librerías externas.

## Requisitos

- Servidor dedicado de **Minecraft 1.21.1** con **Fabric Loader 0.20.1** o superior y **Java 21**.
- **Fabric API**.
- **Placeholder API** 2.4.0 o superior (el modpack usa `placeholder-api-2.4.2+1.21`). No va
  empaquetada dentro del jar: tiene que estar en `mods/`.
- Opcional: **Serene Seasons**, para mostrar la estación en el panel lateral.

## Instalación

1. Compilar el mod:

   ```bash
   ./gradlew build
   ```

2. Copiar `build/libs/chinchulinescore-<versión>.jar` (no el `-sources`) a la carpeta `mods/`
   del servidor, junto a Placeholder API.
3. Arrancar el servidor. La configuración se genera en `config/chinchulinescore/`.
4. Opcional: vincular Twitch (ver [`twitch.json`](#twitchjson)).

## Comandos

### Para todos los jugadores

| Comando | Qué hace |
|---|---|
| `/panel` | Muestra u oculta tu panel lateral. También `/panel on` y `/panel off`. Se recuerda entre sesiones. |
| `/twitch` | Muestra u oculta el chat de Twitch. También `/twitch on` y `/twitch off`. Se recuerda entre sesiones. |
| `/twitch alertas` | Activa o apaga las alertas de follows, subs, raids y bits. También `/twitch alertas on` y `/twitch alertas off`. Se recuerda entre sesiones. |
| `/twitch ayuda` | Lista los comandos de Twitch (también `/twitch help`). Muestra si tienes el chat y las alertas activados; a los ops también les muestra los comandos de administración y el estado del bot. Al pasar el ratón por un comando sale el detalle, y al hacer clic se escribe (no se ejecuta). |

### Para operadores (nivel 2)

| Comando | Qué hace |
|---|---|
| `/chinchulines reload` | Recarga toda la config. Si un archivo tiene errores, avisa y conserva la config anterior. |
| `/chinchulines welcome preview first` | Muestra la bienvenida de primer ingreso sobre ti. |
| `/chinchulines welcome preview return` | Muestra la bienvenida de reingreso sobre ti. |
| `/chinchulines shutdown <segundos> [motivo]` | Cuenta regresiva y apagado. Si no hay nadie conectado, apaga al instante. Un segundo comando reemplaza la cuenta en curso. |
| `/chinchulines shutdown cancel` | Cancela la cuenta regresiva. |
| `/chinchulines twitch` | Lo mismo que `/twitch ayuda`. |
| `/chinchulines twitch login` | Vincula la cuenta del bot de Twitch: responde con un enlace y un código para twitch.tv/activate. |
| `/chinchulines twitch logout` | Cierra la sesión de Twitch y borra el token. |
| `/chinchulines twitch status` | Estado de la conexión con Twitch, cuenta, canal, si se envía el chat a Twitch y último error. |
| `/chinchulines twitch enviar on\|off` | Activa o apaga el envío del chat de Minecraft a Twitch (cambia `toTwitch` en `twitch.json`, así que se recuerda). Al apagarlo se descartan los mensajes que aún no salieron. Sin `on`/`off`, dice cómo está. |
| `/chinchulines twitch test <tipo>` | Alerta de ejemplo: `follow`, `sub`, `resub`, `gift`, `giftbomb`, `raid` o `bits`. Desde el juego solo la ve quien la lanza; desde la consola, todos. |

## Configuración

Todos los archivos se crean con valores por defecto al arrancar, en `config/chinchulinescore/`.
Si a un archivo le faltan claves nuevas, se completan solas. Los cambios se aplican con
`/chinchulines reload`.

| Archivo | Para qué sirve |
|---|---|
| [`core.json`](#corejson) | Activar o desactivar cada feature. |
| [`welcome.json`](#welcomejson) | Bienvenida de primer ingreso y de reingreso. |
| [`chat.json`](#chatjson) | Formato del chat, menciones, markdown y emoticones. |
| [`shutdown.json`](#shutdownjson) | Avisos de la cuenta regresiva y mensaje de desconexión. |
| [`tablist.json`](#tablistjson) | Header y footer de la lista de jugadores. |
| [`motd.json`](#motdjson) | MOTD de la lista de servidores. |
| [`panel.json`](#paneljson) | Panel lateral. |
| [`twitch.json`](#twitchjson) | Puente con Twitch y alertas. |
| `twitch-token.json` | Token de Twitch. Se crea al hacer `/chinchulines twitch login`. **Secreto**: no se comparte. |

El estado de cada mundo se guarda aparte, en `world/chinchulinescore/`: el contador de días del
panel y qué jugadores ocultaron el panel, el chat de Twitch o las alertas.

Los tiempos van en ticks (20 ticks = 1 s).

### Formato de texto

Los textos de la config usan las etiquetas de [Placeholder API](https://placeholders.pb4.eu/):

- Colores: `<gold>`, `<gray>`, `<#FF8800>`…
- Estilos: `<b>` (negrita), `<i>`, `<u>`.
- Degradado: `<gr #FFD700 #FF8C00>texto</gr>`. Arcoíris: `<rb>texto</rb>`.
- Placeholders: `%player:name%`, `%server:online%`, `%server:max_players%` y los que registren
  otros mods.

Cada archivo admite además sus propias variables `${…}`, descritas en su sección.

### `core.json`

Interruptor de cada feature (`true`/`false`).

### `welcome.json`

- `delayTicks`: espera tras conectarse antes de lanzar la bienvenida.
- `firstJoin` / `returning`: primer ingreso y reingreso. Cada uno tiene:
  - `title`, `subtitle`: texto con formato. Vacío = no se muestra.
  - `fadeInTicks`, `stayTicks`, `fadeOutTicks`: animación del title.
  - `broadcast`: mensaje de chat para todos los jugadores conectados. Vacío = sin anuncio.
  - `sounds`: lista de `{ id, volume, pitch, delayTicks }`. Solo los oye quien entra.
    Sirve cualquier sonido vanilla (`minecraft:entity.player.levelup`, …) o de un resource pack.
  - `particles`: espiral ascendente visible para los jugadores cercanos. `types` admite solo
    partículas simples (`minecraft:end_rod`, `minecraft:heart`, `minecraft:totem_of_undying`, …);
    cada brazo de la espiral usa el siguiente tipo. `burstCount` es el estallido final
    (0 = sin estallido).

El primer ingreso se detecta con la estadística vanilla `leave_game`: si el jugador nunca salió
del servidor, es su primera vez. Los jugadores que ya existían reciben la versión de reingreso.

### `chat.json`

- `format`: línea de chat. Variables `${player}` (apodo) y `${message}`.
- `joinFormat`, `leaveFormat` (`${player}`) y `deathFormat` (`${message}`, el mensaje vanilla
  traducido). Una plantilla vacía oculta ese mensaje.
- Menciones: `@nombre` o `@apodo`. `mentionFormat`, `mentionedPrefix` (solo lo ve el mencionado),
  `mentionActionbar`, `mentionSound`. `@everyone` exige `everyonePermissionLevel` (op 2).
- `markdown` (`**negrita**`, `*cursiva*`, `~~tachado~~`, `||spoiler||`), `links`, `linkColor`.
- `emoticons`: `:nombre:` → texto con formato. `:item:` y `:pos:` son fijos.

Notas:

- Lo que escriben los jugadores **nunca** se interpreta como etiquetas `<…>` ni placeholders `%…%`.
- Los mensajes se reenvían como mensajes del sistema: no llevan firma (no hay reportes de chat a
  Mojang) y no respetan la lista de bloqueados de cada cliente.
- Los listeners corren después de los de otros mods, así que el `/mute` de FTB Essentials sigue
  funcionando.
- Los logros, `/msg`, `/me` y `/say` quedan vanilla.

### `shutdown.json`

Avisos por chat en `chatAt`, title en `titleAt` y cuenta final desde `countdownFrom` (segundos
restantes). Variables: `${time}`, `${seconds}`, `${reason}`.

`disconnectMessage` se muestra en **cualquier** apagado del servidor dedicado (comando, `/stop` o
señal de Docker).

### `tablist.json`

`header` y `footer` de la lista de jugadores, renderizados para cada jugador cada `updateTicks`.

### `motd.json`

`line1` y una `line2` elegida al azar de la lista en cada consulta de la lista de servidores (con
un solo elemento, siempre sale esa). Reemplaza el `motd` de `server.properties` mientras la
feature está activa.

Con `center: true` el mod centra cada línea con espacios: mide el texto con la fuente vanilla
(negrita incluida) contra `width` píxeles (270 = ancho del área en la lista de servidores). No
hace falta poner espacios al inicio en la config; si queda corrido, ajustar `width`.

### `panel.json`

Panel lateral por jugador: `title` y hasta 15 `lines` (una línea vacía deja un espacio).

Variables:

| Variable | Valor |
|---|---|
| `${day}` | Día del mundo (ver abajo). |
| `${deaths}` | Muertes del jugador. |
| `${playtime}` | Tiempo de juego del jugador. |
| `${season}` | Estación: Primavera, Verano… |
| `${subseason}` | Subestación: Mediados de invierno… |
| `${seasonIcon}` | Icono con el color de la estación. |

También admite placeholders de Placeholder API.

**Estaciones.** Las tres variables de estación necesitan
[Serene Seasons](https://www.curseforge.com/minecraft/mc-mods/serene-seasons). Serene Seasons no
trae placeholders: el Core lee la estación del overworld con su API, y los nombres los traduce el
juego de cada jugador. Sin el mod, las líneas que usan estas variables no se muestran. Si
`panel.json` aún tiene las líneas por defecto de antes de la 0.4.0, se añade sola la de la
estación; si lo personalizaste, hay que añadirla a mano.

**Contador de días.** `${day}` es el día del mundo con contador propio. Suma cada vez que la hora
del overworld pasa a otro día (también al dormir) y nunca retrocede: ni al reiniciar el servidor
ni si algo reinicia la hora (un `/time set`, un mod). Por eso una noche saltada con
`/time set day` no cuenta; con `/time add` sí. La primera vez en un mundo se estima con lo mayor
entre la hora del mundo y su edad real. Se guarda en `world/chinchulinescore/panel.json`, y el
log muestra el día al arrancar y avisa si la hora del mundo retrocede.

El panel no toca el scoreboard real: si algo usa la barra lateral vanilla, el panel la tapa para
quien lo tenga activado. Quién lo ocultó se guarda en `world/chinchulinescore/panel.json`.

### `twitch.json`

Vincula el chat de un canal de Twitch con el del servidor, en los dos sentidos. El mod se conecta
directo a Twitch: no hace falta abrir puertos ni tener PapoiBot encendido.

#### Preparación (una sola vez)

1. `clientId` y `channel` ya vienen configurados con la app «Chinchulines Core» (tipo **Public**,
   creada en https://dev.twitch.tv/console/apps) y el canal `lazarydev`. Solo hay que cambiarlos
   para otra app u otro canal, y luego ejecutar `/chinchulines reload`.
2. Ejecutar `/chinchulines twitch login`, en el juego o en la consola: abrir el enlace, iniciar
   sesión con la **cuenta del bot** (PapoiBot) y escribir el código. El enlace y el código también
   salen en el log del servidor, por si el comando se lanzó por RCON.

#### Chat

- `delayTicks`: cada mensaje de Twitch espera esto antes de mostrarse (60 = 3 s). Si en ese
  tiempo un mod o PapoiBot lo borra, da timeout a su autor o limpia el chat, no llega a aparecer.
  PapoiBot suele decidir en milisegundos, pero con la cola llena puede tardar hasta 3 s: si se
  cuela algún mensaje borrado, subirlo (por ejemplo a 100). En modo sombra PapoiBot no borra nada.
- `format`: `${user}` (nombre con su color de Twitch, o `defaultNameColor`) y `${message}`. El
  mensaje va como texto plano: sin formato ni links clicables. Vacío = no mostrar el chat de Twitch.
- `ignorePrefixes` (`!` por defecto) e `ignoreUsers`: mensajes de Twitch que no se muestran. Lo
  que publica la propia cuenta del bot tampoco (sus avisos y el eco del chat de Minecraft).
- `toTwitch`, `toTwitchFormat` (`${player}`, `${message}`): el chat de los jugadores se publica
  en Twitch con la cuenta del bot, como mucho un mensaje por segundo. La plantilla no puede
  empezar por una variable: la cuenta es mod y un jugador podría mandar comandos `!…`. PapoiBot no
  modera estos mensajes, porque ignora a su propia cuenta. `toTwitch` también se cambia desde el
  juego con `/chinchulines twitch enviar on|off`.

#### Alertas (`alerts`)

Cuando alguien hace follow, se suscribe, regala subs, hace raid o manda bits, todos los jugadores
lo ven en pantalla (cada uno las apaga con `/twitch alertas`), y queda una línea `[Twitch] …` en
el log.

- `follow`, `sub`, `resub`, `gift` (una sub regalada), `giftBomb` (varias de golpe), `raid`,
  `bits`: cada una con `title`, `subtitle`, `actionbar` (texto sobre la barra de items), tiempos
  del title y `sounds` (como en `welcome.json`). Las tres vacías = esa alerta apagada.
- Variables: `${user}` en todas; `${tier}` (1, 2, 3 o Prime) en `sub` y `resub`; `${months}` en
  `resub`; `${recipient}` en `gift`; `${count}` en `giftBomb`; `${viewers}` en `raid`; `${bits}`
  en `bits`.
- `minBits`: mínimo de bits para mostrar la alerta.
- Los titles salen de uno en uno para no pisarse, y los follows esperan detrás de subs, raids y
  bits: una oleada de follows tras una raid no los retrasa. Como mucho esperan 5 follows; los
  demás se descartan. Un mismo usuario solo avisa un follow por sesión del servidor. Una alerta
  que solo usa `actionbar` va en su propia fila, sin esperar a los titles.
- Twitch solo avisa de un resub si el espectador decide compartirlo en el chat; las renovaciones
  que no se comparten no generan alerta.

#### Token y migraciones

- El token se guarda en `config/chinchulinescore/twitch-token.json`: es **secreto**, no lo
  compartas. Twitch lo renueva solo; si el servidor pasa más de 30 días apagado, hay que volver a
  hacer `login`.
- Los follows necesitan el permiso `moderator:read:followers`: con un token anterior a la 0.3.0
  hay que repetir `/chinchulines twitch login`. Mientras tanto, todo lo demás funciona.
- Desde la 0.4.0 el follow es un title. Si `twitch.json` aún tiene el follow de la 0.3.0 sin
  cambios, se actualiza solo; si lo personalizaste, se respeta.
- Quién ocultó el chat con `/twitch` se guarda en `world/chinchulinescore/twitch.json`.

## Desarrollo

### Requisitos

- **JDK 25 o superior** para ejecutar Gradle (Loom 1.19 lo exige).
- **JDK 21** instalado: el mod se compila y se prueba con un toolchain de Java 21, que es lo que
  usa Minecraft 1.21.1. Gradle lo detecta entre los JDK instalados.

### Comandos

| Comando | Qué hace |
|---|---|
| `./gradlew build` | Compila el mod y genera el jar en `build/libs/`. |
| `./gradlew runServer` | Levanta un servidor de prueba en `run/`. La primera vez hay que aceptar el EULA en `run/eula.txt`. |
| `./gradlew clean` | Borra los artefactos de compilación. |

La carpeta `run/` está en `.gitignore`.

### Estructura del proyecto

```text
src/
├── main/
│   ├── java/com/chinchulines/core/
│   │   ├── ChinchulinesCore.java   # Entrypoint: registra las features
│   │   ├── command/                # Árbol de /chinchulines
│   │   ├── config/                 # Carga, validación y recarga de los JSON
│   │   ├── feature/                # Interfaz Feature y FeatureManager
│   │   ├── features/               # Una carpeta por feature
│   │   │   ├── chat/
│   │   │   ├── motd/
│   │   │   ├── panel/
│   │   │   ├── shutdown/
│   │   │   ├── tablist/
│   │   │   ├── twitch/
│   │   │   └── welcome/
│   │   ├── mixin/                  # MinecraftServerMixin (MOTD)
│   │   ├── scheduler/              # TickScheduler
│   │   ├── text/                   # Formato de texto y medición de ancho
│   │   └── util/                   # Sonidos, titles y búsqueda en registros
│   └── resources/                  # fabric.mod.json y config de mixins
└── client/java/…                   # Entrypoint de cliente (vacío por ahora)
```

Detalles técnicos:

- Se usan los mappings oficiales de Mojang.
- Los subcomandos deben ser nodos literales: los clientes sin el mod no conocen tipos de argumento
  propios.
- Cuando una feature necesite contenido de cliente (items, bloques, GUIs), va en `src/client` y el
  mod pasa a ser obligatorio también en el modpack.

## Agregar una feature nueva

1. Crear `features/<nombre>/<Nombre>Feature.java` implementando `Feature`
   (`id()`, `register()` y opcionalmente `loadConfig()`, `registerCommands()` y
   `registerRootCommands()`).
2. Si tiene config, crear una clase con constructor sin argumentos y valores por defecto en los
   campos (no records). `ConfigManager` la crea, completa claves nuevas y la valida.
3. Sumarla a la lista en `ChinchulinesCore.onInitialize`.
4. En los listeners, comprobar `ChinchulinesCore.isEnabled(id())` para respetar `core.json`.

`registerCommands()` cuelga subcomandos de `/chinchulines`; para comandos que puedan usar todos
los jugadores (fuera de `/chinchulines`), implementar `registerRootCommands()`.

Utilidades disponibles:

- `TickScheduler`: ejecutar código con retraso o repetido. Guardar UUIDs, no objetos `ServerPlayer`.
- `TextFormatter`: texto de config → `Component` con formato, placeholders y variables `${…}`
  (las variables se insertan después de parsear, así que es seguro pasarles texto de jugadores).
- `Sounds`, `Titles`: sonidos y titles para un jugador.
- `RegistryLookup`: sonidos y partículas a partir de ids de la config.

## Licencia

Distribuido bajo la licencia MIT. Ver [`LICENSE`](LICENSE).
