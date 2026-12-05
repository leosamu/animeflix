# Publicar móvil y TV con GitHub CLI

El proyecto utiliza `gh` para consultar CI, preparar una release en borrador, adjuntar los dos APK y comprobar los hashes almacenados en GitHub antes de publicar. No hace falta usar el formulario web de Releases. La autorización inicial de la CLI sí requiere completar el flujo de GitHub.

## Preparación local

Instalar GitHub CLI desde <https://cli.github.com/> o colocar la distribución oficial de Windows en `.tools/gh/bin/gh.exe`. El wrapper también admite `gh` instalado en PATH.

```powershell
./scripts/github.ps1 auth login --hostname github.com --git-protocol https --web
./scripts/github.ps1 auth status
```

El wrapper respeta `GH_CONFIG_DIR` si ya está definido; en caso contrario utiliza `.tools/github-auth`, excluido de Git. En este entorno Windows no permite el almacén del sistema y `gh` guarda las credenciales en ese directorio. No incluirlo en archivos de fuentes ni adjuntarlo a releases. No mostrar `gh auth token` en logs.

## Publicación

Compilar y preparar primero la entrega en `dist/<tag>/`, con estos archivos:

- `AnimeFlix-Mobile.apk` y `AnimeFlix-TV.apk`, ambos de tipo release.
- `release-manifest.json`, con `tag`, `sourceCommit`, `sourceHasUncommittedChanges: false` y los dos elementos de `artifacts` con paquete, versión, `sha256`, `debuggable: false` y `buildType: release`.
- `RELEASE-NOTES.md` y `SHA256SUMS.txt`.

Comprobar y conservar la misma clave de firma que la entrega anterior. Un cambio de clave requiere una decisión explícita y un aviso de reinstalación; no sirve como actualización ordinaria de Android.

Después de subir el commit validado a `main`, terminar correctamente `Android checks` y ejecutar la prueba de mando de TV sobre ese mismo commit:

```powershell
./scripts/github.ps1 workflow run tv-remote.yml --repo leosamu/animeflix --ref main
```

Cuando `TV remote navigation` haya terminado correctamente:

```powershell
./scripts/publish-release.ps1 -Tag v0.11.3-tv-preview.1
```

El script exige `main` limpia, el commit exacto del manifiesto tanto local como remoto, CI correcta y ambos APK presentes con sus hashes. Crea un borrador con todos los adjuntos, verifica tamaños y SHA-256 devueltos por GitHub y solo después publica como prerelease. No sobrescribe una release pública. Si una subida queda incompleta, conserva el borrador y detiene la publicación para revisarlo.

Para verificar una entrega existente sin modificarla:

```powershell
./scripts/publish-release.ps1 -Tag v0.11.2-tv-preview.1 -CheckOnly
```

Documentación oficial: <https://cli.github.com/manual/gh_release_create>, <https://cli.github.com/manual/gh_release_edit> y <https://cli.github.com/manual/gh_auth_login>.
