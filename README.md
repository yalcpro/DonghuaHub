# DonghuaHub

App Android para explorar los catálogos de **mundodonghua.com** y **seriesdonghua.com**, descargar capítulos sin navegar, y recibir alertas (o descarga automática solo con WiFi) cuando sale un episodio nuevo.

## Compilar el APK con GitHub Actions

Cada `push` a `main` compila un APK **firmado** y lo publica como artifact y como GitHub Release. Como todos los APK usan la misma keystore, cada versión se instala encima de la anterior.

### 1. Crear la keystore (una sola vez, guárdala bien)

```bash
keytool -genkeypair -v -keystore donghuahub.jks -alias donghuahub \
  -keyalg RSA -keysize 2048 -validity 36500
```

Anota las contraseñas que elijas. **Si pierdes esta keystore no podrás actualizar la app encima de la anterior.**

### 2. Convertirla a base64

```bash
base64 -w0 donghuahub.jks > donghuahub.jks.b64     # Linux
base64 -i donghuahub.jks | tr -d '\n' > donghuahub.jks.b64   # macOS
```

### 3. Cargar los secrets en GitHub

Repositorio → Settings → Secrets and variables → Actions → New repository secret:

| Secret | Valor |
|---|---|
| `KEYSTORE_BASE64` | contenido de `donghuahub.jks.b64` |
| `KEYSTORE_PASSWORD` | contraseña de la keystore |
| `KEY_ALIAS` | `donghuahub` |
| `KEY_PASSWORD` | contraseña de la clave |

### 4. Subir el proyecto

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
