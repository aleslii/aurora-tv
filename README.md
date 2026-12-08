# Aurora TV

App para Android TV / TV Box / Fire TV / móvil: **TV en directo, películas, series, libros e IPTV** en un solo sitio, con los colores de Jellyfin.

## Qué hace (versión 0.1, para revisar)
- **Todo junto**: Inicio (seguir viendo, novedades), TV en directo, Películas, Series (temporadas y episodios), Libros, IPTV (lista M3U), Buscar y Ajustes.
- **Reproducción directa siempre** (ExoPlayer/Media3, máxima calidad, 4K/HDR/Dolby): la app **nunca** pide a Jellyfin que transcodifique.
  Antes de reproducir comprueba si el aparato puede con el vídeo (códec, resolución, fps, HDR/Dolby Vision, audio o passthrough).
  Si no puede, **avisa y no reproduce**.
- **Aviso automático de VPN**: indicador siempre visible y aviso al abrir si no hay VPN (se puede desactivar).
- **Dispositivo ligado al usuario**: cada aparato tiene un código fijo (pantalla de entrada y Ajustes).
  Hoy se controla desde Jellyfin (ver abajo); más adelante desde el plugin.
- **Actualizaciones dentro de la app**: cada vez que se sube un cambio a `main`, GitHub compila y publica una versión;
  la app la detecta al abrir (o en Ajustes → Buscar actualización), la descarga y la instala encima.

## Cómo se compila (sin instalar nada)
1. Crea un repositorio en GitHub (por ejemplo `aurora-tv`) y sube **todo** el contenido de esta carpeta.
   Para que la app pueda comprobar las actualizaciones, el repositorio tiene que ser **público**
   (o habrá que publicar las versiones en otro sitio).
2. Añade los 4 secretos de firma (fichero `SECRETOS_GITHUB.txt`, que va aparte y **no** se sube).
3. Pestaña **Actions** → «Compilar APK» → se ejecuta sola en cada subida (o pulsa *Run workflow*).
4. Cuando acabe: pestaña **Releases** → descarga `aurora-tv.apk` e instálala en la tele
   (con «Downloader» o un pendrive; hay que permitir «orígenes desconocidos»).

## Dispositivo ligado al usuario (ya, sin plugin)
En Jellyfin: Panel de control → Usuarios → (usuario) → **Acceso** → desmarca «Habilitar acceso desde todos los dispositivos»
y marca solo los aparatos permitidos (aparecen como «Aurora TV» con su nombre). Un aparato no autorizado no puede entrar.

## Más adelante (plugin)
- La dirección del servidor la dará el plugin (`/AuroraTv/Config`) y dejará de pedirse al entrar.
- Alta/baja de aparatos por usuario desde el plugin.
