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
