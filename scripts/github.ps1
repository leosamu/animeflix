# Use the project-local GitHub CLI and its ignored authentication directory.
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path $PSScriptRoot -Parent
$bundled = Join-Path $projectRoot '.tools/gh/bin/gh.exe'
$cli = if (Test-Path $bundled) { $bundled } else { (Get-Command gh -ErrorAction Stop).Source }
if (-not $env:GH_CONFIG_DIR) { $env:GH_CONFIG_DIR = Join-Path $projectRoot '.tools/github-auth' }
& $cli @args
if ($LASTEXITCODE -ne 0) { throw "GitHub CLI exited with code $LASTEXITCODE" }
