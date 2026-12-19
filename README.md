# DonghuaHub

App Android para explorar los catálogos de **mundodonghua.com** y **seriesdonghua.com**, descargar capítulos sin navegar, y recibir alertas (o descarga automática solo con WiFi) cuando sale un episodio nuevo.

## Compilar el APK con GitHub Actions

Cada `push` a `main` compila un APK **firmado** y lo publica como artifact y como GitHub Release. Como todos los APK usan la misma keystore, cada versión se instala encima de la anterior.

### 1. Crear la keystore (una sola vez, guárdala bien)

Sin Java (por ejemplo en Termux), solo con openssl:

```bash
read -s -p "Contraseña: " PASS; echo
openssl req -x509 -newkey rsa:4096 -sha256 -days 36500 -nodes \
  -keyout key.pem -out cert.pem -subj "/CN=DonghuaHub/O=cu.donghuahub.app/C=CU"
openssl pkcs12 -export -inkey key.pem -in cert.pem \
  -name donghuahub -out donghuahub-release.p12 -passout pass:"$PASS"
rm key.pem cert.pem

echo "KEYSTORE_BASE64:"; base64 -w0 donghuahub-release.p12; echo
```

Guarda `donghuahub-release.p12` y la contraseña. **Si pierdes esta keystore no podrás actualizar la app encima de la anterior.**

> En un PKCS12 la contraseña de la clave es la misma que la de la keystore, así que `KEYSTORE_PASSWORD` y `KEY_PASSWORD` llevan el mismo valor, y `KEY_ALIAS` es el de `-name` (`donghuahub`).
> Con un `.jks` creado con `keytool`, añade además la variable `KEYSTORE_TYPE=jks` en el workflow.

### 2. Cargar los secrets en GitHub

Repositorio → Settings → Secrets and variables → Actions → New repository secret:

| Secret | Valor |
|---|---|
| `KEYSTORE_BASE64` | la línea que imprime el último comando (base64 completo) |
| `KEYSTORE_PASSWORD` | la contraseña que escribiste |
| `KEY_ALIAS` | `donghuahub` |
| `KEY_PASSWORD` | la misma contraseña |

### 3. Subir el proyecto

```bash
git init && git add . && git commit -m "DonghuaHub"
git branch -M main
git remote add origin https://github.com/TU_USUARIO/DonghuaHub.git
git push -u origin main
```

El APK aparece en **Actions → Build APK → Artifacts** y en **Releases**.

## Notas de uso

- Los selectores/patrones de cada fuente están en `app/src/main/assets/sources.json` y se pueden editar desde **Ajustes → Fuentes** sin recompilar.
- La detección del video de cada capítulo usa varios métodos (HTML directo, extractores de servidores, y un WebView oculto como último recurso). Si una página cambia, ajusta el JSON o revisa los extractores en `resolver/`.
- Para la hora exacta de las alertas, concede en Ajustes → Asistente de permisos: notificaciones, alarmas exactas y exclusión de optimización de batería.

## Estado del proyecto (léelo antes del primer build)

- El código se escribió sin poder compilarlo (el entorno de desarrollo no tenía Android SDK). El primer build en GitHub Actions puede mostrar errores menores de compilación; pega el log y se corrigen.
- Los scrapers se apoyan en patrones de enlace (`/donghua/{slug}`, `/ver/{slug}/{n}`, `/{slug}-episodio-{n}/`), no en clases CSS. No se probaron contra las páginas en vivo: si una lista sale vacía o sin portadas, ajusta `sources.json` desde Ajustes > Fuentes.
- Ninguna de las dos fuentes tiene buscador configurado (`searchUrl` vacío): el buscador usa el catálogo guardado y, la primera vez, descarga la lista completa de cada fuente.
- La extracción del video depende de los servidores que use cada capítulo. Hay extractores para Dailymotion, OK.ru y Rumble, uno genérico (con desempaquetado de JS) y un WebView oculto de respaldo. Un servidor nuevo puede requerir un extractor nuevo en `resolver/VideoResolver.kt`.
- Los capítulos "Limitados" (Patreon) se muestran con candado y no se descargan.
- Falta el filtro por género en el catálogo.
- Descarga automática desde una alarma: Android 12+ puede impedir iniciar el servicio en primer plano desde segundo plano. En ese caso la descarga sigue en la app, pero sin notificación de progreso y con riesgo de que el sistema la detenga; si pasa, se reanuda al abrir la app.

## Novedades (v1.1)
- Catálogo: filtros Todas / En emisión / Finalizadas / Películas (Todas: emisión A–Z, finalizadas A–Z, películas A–Z).
- Botón de buscar arriba a la derecha en Inicio, Catálogo, Siguiendo y Descargas.
- Inicio: sección expandible "Siguiendo" al principio. Nueva pestaña "Siguiendo".
- Capítulos: ordenar por "Más recientes primero" (por defecto) o "Más antiguos primero".
- Diseño: iconos Material 3, tema Sistema/Claro/Oscuro y colores dinámicos (Material You).
- Descargas estilo 1DM: WebView oculto que elige servidor (Dailymotion → OK.ru → Rumble → VOE), pulsa play e intercepta .m3u8/.mp4; y "Detectar manualmente" (icono radar) si falla.
- Base de datos v2 con migración (no se pierden seguidas ni descargas).

## Novedades (v1.2)
- MundoDonghua: el video se obtiene **manualmente** (botón de descarga → "Detectar video"). Tras pulsar play aparecen los enlaces con calidad (720p…), dimensiones, tamaño aproximado y duración.
- Descargas más rápidas: 24 segmentos HLS en paralelo, MP4 con 8 conexiones, sin espera de resolución en descargas manuales.
- Calidad preferida basada en la calidad comercial (1280x544 = 720p).
- Carpeta de descarga configurable (por defecto Download/DonghuaHub) y carpeta por serie.
- "Avisar de nuevos capítulos": revisa a las 9:00 p. m. los días en que salieron los 3 últimos capítulos; reintenta cada 30 min durante 2 h; la notificación lleva al capítulo.
- Añadir fuentes personalizadas (con advertencia).

## v1.2.1
- Descarga automática: se descartan videos de menos de 15 minutos (avances/anuncios); se prueba el siguiente enlace hasta encontrar uno mayor.
- Cada capítulo tiene dos botones: Descargar (automático, todas las fuentes) y Navegador (abre la web para detectar el video manualmente).
