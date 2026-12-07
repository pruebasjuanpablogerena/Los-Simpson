# LaMovie (WebTV) – navegador web para Android y Google TV

## Compilar en GitHub (sin instalar nada)
1. Crea un repositorio en GitHub y sube **todo el contenido** de esta carpeta (incluida `.github/`).
2. Ve a la pestaña **Actions** → "Build APK" (se ejecuta sola con cada push; o pulsa *Run workflow*).
3. Cuando termine (≈3-5 min) abre la ejecución y descarga **LaMovie-APK** en *Artifacts* → dentro está `app-debug.apk`.

La app abre directo `https://lamovie.org/series/los-simpson-1989/` tras la imagen de inicio.
Para cambiar la página de arranque: edita `DEFAULT_URL` en `Utils.kt`, o dentro de la app abre la barra y pulsa **📌 Fijar como inicio**.


Escribes una dirección web y se abre dentro de la app. Funciona en celular (táctil) y en Google TV (solo control remoto).

## Compilar
1. Instala Android Studio (Koala o más nuevo) y ábrelo con **File ▸ Open ▸ carpeta WebTV**.
2. Espera el "Gradle Sync" (descarga lo necesario solo).
3. **Build ▸ Build Bundle(s) / APK(s) ▸ Build APK(s)** → `app/build/outputs/apk/debug/app-debug.apk`.

## Instalar en Google TV
1. Ajustes ▸ Sistema ▸ Acerca de ▸ pulsa 7 veces en "Compilación" (activa opciones de desarrollador).
2. Opciones de desarrollador ▸ activa **Depuración por USB / ADB por red**.
3. En el PC: `adb connect IP_DE_TU_TV:5555` y luego `adb install app-debug.apk`.
   (Alternativa: sube el APK a Drive y usa la app "Downloader" o "Send Files to TV".)
4. Abre WebTV desde "Tus aplicaciones".

## Control remoto (Google TV / Onn 4K)
El control del Onn 4K no tiene tecla de menú ni Play/Pausa, por eso el menú se abre con **↑ arriba del todo** o **manteniendo Atrás**.

| Botón | Acción |
|---|---|
| Flechas | **Saltan de botón en botón** (el elegido se resalta en naranja) |
| OK | Pulsar el elemento resaltado |
| Al abrir la app | Aparece al instante el selector: **temporadas a la izquierda, capítulos a la derecha**, con botones ▶ Continuar y ⏭ Siguiente |
| Al abrir un capítulo | El reproductor queda resaltado: pulsa **OK** para reproducir |
| ↑ cuando no hay nada más arriba, o mantener Atrás | Abre el menú |
| Pulsar OK sobre un reproductor | Activa el **cursor** (ratón); Atrás para salir de él |
| Atrás | Cierra lo abierto / página anterior / sale de la app |

Menú: 📺 Capítulos · ⏭ Siguiente · ◀ Atrás · ▶ Adelante · 📋 Enlaces · 🎯 Modo Salto/Cursor · ⟳ · 🔍± Texto · 🖥 Escritorio · ☆ Favorito · 📌 Fijar inicio · ⌨ Ir a otra web · 🏠 Mis páginas.

## 🛡 Bloqueo de publicidad y ventanas molestas
- **Se cierra sola** la ventana "¿Necesitas ayuda con tu cuenta?" / canal de Telegram cada vez que aparece.
- **Bloqueo de red:** lista de redes de anuncios y *popunder* (también dentro del reproductor, antes y después de dar play).
- **Redirecciones y ventanas emergentes:** se bloquean los saltos a otros sitios, los `window.open`, los enlaces `intent:`/`market:`/`tg:` y las descargas automáticas.
- **Capas invisibles** que roban el primer clic del reproductor y banners (`adsbygoogle`, etc.) se ocultan.
- Menú **🛡 Anuncios**: activar/apagar, ver qué se bloqueó, bloquear/permitir dominios a mano, permitir una redirección bloqueada y **ver el informe** (cópialo o mándame captura para afinar la lista).
- El botón ☰ del celular ahora es más pequeño, semitransparente y **se puede arrastrar**.

## 🧠 Funciones inteligentes (v4)
- **Modo cine:** en la página de un capítulo el reproductor se expande a toda la pantalla (sin pedir pantalla completa) y empieza solo.
- **Control del reproductor con el control remoto** (funciona también dentro del iframe): OK = pausa/play · ◀ ▶ = −10 s / +10 s (mantén pulsado para saltos más largos) · ▲ = info (otra vez: menú) · ▼ = cursor para los controles del reproductor · Atrás = salir del modo cine.
- **Retomar donde lo dejaste:** guarda la posición de cada capítulo y la restaura al abrirlo.
- **Siguiente capítulo automático:** al terminar, cuenta regresiva de 10 s (Cancelar / Ahora).
- **Continuar inteligente:** el botón principal ofrece el capítulo empezado o el siguiente si ya lo terminaste; los capítulos muestran ✓ visto o el % avanzado.
- **🔎 Buscar capítulo** (`5x12`, `t5 e12`, `temporada 3`, palabras del título) y **🎲 Al azar** (prefiere los no vistos).
- **Saltar anuncios** del reproductor ("Omitir anuncio") y bloqueo de capas de publicidad dentro del iframe.
- **Reconexión automática:** si se cae el internet, recarga sola al volver.
- **⚙ Ajustes:** activa o desactiva cada función. **🧪 Diagnóstico:** copia un resumen de la página (iframes, capítulos detectados, estructura) para afinar la detección.

## 📺 Elegir temporada y capítulo (v5)
- **Celular:** botón flotante **📺** (arrastrable) y, si prefieres, ☰ ▸ Capítulos. Arriba el selector de temporadas (cuadrícula de números) y debajo los capítulos en cuadrícula de 4 columnas; toca y reproduce. Botón ✕ para cerrar.
- **Google TV:** pantalla grande con temporadas a la izquierda y capítulos a la derecha; las flechas recorren la cuadrícula y OK reproduce.
- **No depende del HTML del sitio:** la app aprende cómo son las URLs de los capítulos (por ejemplo `…-26x16/`) desde cualquier capítulo que abras, o las prueba sola desde la página de la serie, y arma **todas** las temporadas y capítulos. Si la página trae su propia lista (con títulos), esa tiene prioridad.
- Celda **＋** al final de cada temporada (y de las temporadas) para añadir más si el sitio tiene más capítulos de los previstos; si un capítulo no existe (404) la app lo avisa y vuelve al selector.
- Cada capítulo muestra ✓ visto o % avanzado; el botón principal ofrece *Continuar* o *Siguiente*.

## ▶ Reproducción con la API de LaMovie (v6)
LaMovie no tiene una URL por capítulo (es una app web con API interna), por eso las direcciones armadas a mano daban error.
Ahora la app usa la misma API que el sitio (`/wp-api/v1`):
- **Lista de temporadas y capítulos:** incluida en la app (`assets/simpsons.json`, 30 temporadas · 662 capítulos) y actualizada desde la API cada 12 h.
- **Reproductor:** al elegir un capítulo pide a la API sus reproductores (primero vimeos.net, igual que el sitio; luego el servidor alterno) y los carga en una página mínima con el origen `lamovie.org`, como hace la web. Botón **🔁 Servidor** para cambiar si uno falla.
- Al iniciar no se carga la página del sitio: el selector aparece al instante.
- ⚠ en un capítulo = el sitio no tiene reproductor para él (temporadas 29 y 30 al momento de extraerlo); se intenta el servidor alterno.
- Celular: se pone horizontal al reproducir; Atrás vuelve al selector.
- Actualiza `assets/simpsons.json` volviendo a correr `extraer_simpson.mjs` si quieres una copia más nueva.

## 🎨 Imagen
Icono (Homero + botón play), pantalla de inicio vertical para celular, horizontal para TV y banner de Google TV hechos con las imágenes proporcionadas.

## 🧠 Memoria de servidores y reproducción automática (v7)
- La app **recuerda qué servidor funciona** (por dominio) y cuál falla; los que mejor responden se prueban primero en los capítulos siguientes.
- Si un servidor no entrega video en ~14 s, **pasa solo al siguiente** y lo anota; cuando uno funciona, **arranca el video solo**.
- Al terminar un capítulo empieza el **siguiente automáticamente** (cuenta de 5 s: *Ahora*, *🎲 Al azar* o *Cancelar*). También detecta el final aunque el reproductor no avise.
- **🎲 Al azar** (selector, menú y fin de capítulo): elige cualquier capítulo de cualquier temporada que tenga video.
- La app se llama ahora **Los Simpson**.

## ⏳ Cortes de carga / búfer (v8)
- El bloqueo de anuncios **ya no puede bloquear trozos de video** (`.m3u8`, `.ts`, `.mp4`, `.m4s`…) por sus patrones de ruta.
- Los reintentos de arranque ya no pueden **pausar** un video que sí está corriendo.
- Si el video se queda cargando >20 s, la app **cambia de servidor y retoma desde el mismo punto**; si el servidor tiene 3 cortes de más de 4 s, lo anota como lento para ordenarlo después.
- Diagnóstico (🧪) muestra cuántos cortes hubo.

## 💬 Subtítulos (v9)
- **Siempre arrancan apagados** en cada video (también al cambiar de servidor o de capítulo).
- Botón **💬 Subtítulos** en el menú (también la tecla CC del control, si tiene) para activarlos o apagarlos al instante; al activarlos prefiere la pista en español/latino.
- Funciona con subtítulos nativos (`<track>`) y con las capas de subtítulos de los reproductores más comunes. Los subtítulos "quemados" en la imagen no se pueden quitar: prueba otro servidor con 🔁.
