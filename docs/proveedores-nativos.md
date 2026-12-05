# Fuentes y reproducción nativa

Móvil y TV comparten Media3 para reproducir fuentes resueltas. Extraer la fuente y reproducirla son fases distintas:

- MP4Upload: peticiones HTTP y lectura del HTML mediante Jsoup; no necesita WebView para preparar el vídeo.
- Byse, Voe, UPNShare y el servidor denominado HLS: `ProviderVideoResolver` prepara el embed en una WebView y observa el vídeo o las respuestas HLS de la página. Después entrega a Media3 la URL, Referer, User-Agent, cookies y Origin observados. La WebView no es el reproductor final en esta ruta.

Las URL temporales se resuelven al iniciar o reintentar y no se guardan como enlaces permanentes. Para HLS se conserva el manifiesto maestro cuando se conoce, de modo que no se pierdan las pistas de audio y las calidades. Se descartan muestras cortas y URL blob, que Media3 no puede descargar por HTTP.

## Diagnóstico HTTP del 5 de diciembre de 2026

Prueba sobre los enlaces SUB/DUB publicados para `https://animeav1.com/media/kusuriya-no-hitorigoto-3rd-season/1`. Son respuestas desde este PC; no equivalen a una nueva prueba de reproducción Android.

| Servidor | Resultado observado | Implicación |
|---|---|---|
| MP4Upload | HTML con el nuevo reproductor vjs10 y fuente MP4 | Extracción HTTP disponible; el usuario confirma reproducción en 0.11.2. |
| Byse | HTML de aplicación JavaScript. La API pública de ajustes del embed SUB devuelve `captcha_required: true`. | Mantener la preparación con verificación del usuario y pasar después la fuente a Media3. No sustituirla por un resolvedor que omita la verificación. |
| Voe | Los dos embeds del episodio devuelven HTTP 404. | No hay una fuente válida que extraer en esos enlaces. Hace falta volver a probar con un embed operativo antes de implementar o validar extracción HTTP. |
| UPNShare | La API pública de resolución responde 200 y redirige a TurboEmbed; el destino entrega una aplicación JavaScript. | La redirección funciona, pero no es una URL de vídeo. Todavía no se ha validado una extracción HTTP de la fuente final. |
| HLS / Zilla | Los dos embeds devuelven HTTP 403. | La prueba HTTP está rechazada antes de obtener el manifiesto. Media3 ya soporta HLS; el bloqueo está en obtener una fuente accesible. |

HLS es también un formato: Media3 puede reproducir un `.m3u8` accesible con los encabezados necesarios aunque proceda de otro proveedor. Que el servidor llamado HLS rechace una petición no indica falta de soporte del formato.

No se han cambiado los resolvedores durante este diagnóstico ni se afirma que esos cuatro servidores funcionen actualmente en Android. El siguiente paso para eliminar más preparación web es validar un embed Voe operativo o el flujo público de TurboEmbed, conservando el contexto HTTP y comprobando manifiesto, segmentos y primer fotograma en Android. Byse requiere mantener el paso manual cuando solicite verificación.

## Ampliación: Toaru Anbu no Item, episodio 9

Prueba posterior del mismo día con el enlace aportado por el usuario: `https://animeav1.com/media/toaru-anbu-no-item/9`.

- **Voe:** el embed `1cg7trzb4ar4` devuelve un documento de redirección JavaScript a `https://loritrainingstate.com/e/1cg7trzb4ar4`. El destino responde 200 y contiene el reproductor del episodio. La app solo autorizaba los orígenes anteriores `voe.sx` y `susanexpectcare.com`, por lo que su observador de fuentes no se instalaba en el dominio nuevo. Se añade ese origen exacto, sin comodines ni permisos para otros proveedores. Queda pendiente comprobar el primer fotograma con esta compilación en Android.
- **Byse:** la verificación se presenta en la preparación integrada; el usuario la completa y después se entrega la fuente a Media3 conservando el contexto HTTP observado. El recuadro crece cuando hay espacio y se detecta la verificación, manteniendo la misma WebView para no perder la sesión. Se bloquea la entrega de vídeo o manifiestos mientras exista `.captcha-gate`; las pruebas cubren también el paso a vídeo una vez desaparece. La verificación no se resuelve automáticamente. La prueba manual completa en Android sigue pendiente.
- **HLS:** el embed `8aebad8fb91dcd16ef70d08df3eda689` y su manifiesto `/m3u8/8aebad8fb91dcd16ef70d08df3eda689` responden 200. El manifiesto declara inicialización y fragmentos en `/segs/.../init.html` y `/segs/.../000.html`. Esas respuestas son HTTP 403 con una página HTML de bloqueo de Cloudflare, en lugar de los bytes de vídeo. Se reproduce con y sin Range y con Referer del episodio o del embed. Por tanto, en este ejemplo el fallo está después del manifiesto. El reproductor registra la etapa sin URLs ni tokens y muestra un error específico si Zilla rechaza los fragmentos. Estas peticiones se hicieron desde este PC; no prueban el comportamiento actual del navegador o de Android. No se ha eliminado el bloqueo del proveedor.

Esta ampliación corrige la interpretación inicial: los 404 de Voe y el bloqueo del embed HLS observados en Kusuriya no se pueden generalizar a todos los episodios. Un manifiesto 200 tampoco demuestra reproducción si su inicialización o sus fragmentos están bloqueados.
