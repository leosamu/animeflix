param(
    [Parameter(Mandatory)][ValidatePattern('^v\d+\.\d+\.\d+-tv-preview\.\d+$')][string]$Tag,
    [switch]$CheckOnly
)
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path $PSScriptRoot -Parent
$repo = 'leosamu/animeflix'
function GhJson([string[]]$Arguments) {
    $output = & "$PSScriptRoot/github.ps1" @Arguments
    return ($output -join "`n") | ConvertFrom-Json
}
Push-Location $projectRoot
try {
    $folder = Join-Path $projectRoot "dist/$Tag"
    $manifestPath = Join-Path $folder 'release-manifest.json'
    $manifest = Get-Content -LiteralPath $manifestPath -Raw | ConvertFrom-Json
    $sha = $manifest.sourceCommit
    if ($sha -notmatch '^[a-f0-9]{40}$' -or $manifest.tag -ne $Tag -or $manifest.sourceHasUncommittedChanges) { throw 'Invalid source manifest.' }
    $expected = @('AnimeFlix-Mobile.apk','AnimeFlix-TV.apk')
    if ($manifest.artifacts.Count -ne 2 -or @($manifest.artifacts.file | Where-Object { $_ -notin $expected }).Count -gt 0 -or @($manifest.artifacts.file | Sort-Object -Unique).Count -ne 2) { throw 'Both mobile and TV APKs are required.' }
    foreach ($artifact in $manifest.artifacts) {
        $file = Join-Path $folder $artifact.file
        if ($artifact.debuggable -ne $false -or $artifact.buildType -ne 'release' -or (Get-Item -LiteralPath $file).Length -lt 1 -or
            (Get-FileHash -LiteralPath $file -Algorithm SHA256).Hash.ToLowerInvariant() -ne $artifact.sha256) { throw "Invalid APK: $($artifact.file)" }
    }
    $files = @($expected) + @('release-manifest.json','RELEASE-NOTES.md','SHA256SUMS.txt')
    foreach ($name in $files) { if (-not (Test-Path -LiteralPath (Join-Path $folder $name))) { throw "Missing release file: $name" } }
    $sums = @(Get-Content -LiteralPath (Join-Path $folder 'SHA256SUMS.txt'))
    foreach ($artifact in $manifest.artifacts) {
        $entry = '{0}  {1}' -f $artifact.sha256,$artifact.file
        if ($entry -notin $sums) { throw "Checksum list differs from manifest: $($artifact.file)" }
    }
    # Authentication is checked before any remote mutation. Never print tokens.
    & "$PSScriptRoot/github.ps1" auth status --hostname github.com
    if (-not $CheckOnly) {
        if ((git branch --show-current).Trim() -ne 'main' -or (git rev-parse HEAD).Trim() -ne $sha -or @(git status --porcelain).Count -ne 0) { throw 'Publish from clean main at the manifest commit.' }
        $branch = GhJson -Arguments @('api',"repos/$repo/git/ref/heads/main")
        if ($branch.object.sha -ne $sha) { throw 'Push the validated commit to main before publishing.' }
        $runs = @(GhJson -Arguments @('run','list','--repo',$repo,'--workflow','android.yml','--commit',$sha,'--branch','main','--event','push','--limit','1','--json','status,conclusion,url'))
        if ($runs.Count -ne 1 -or $runs[0].status -ne 'completed' -or $runs[0].conclusion -ne 'success') { throw 'Android checks must succeed for this commit.' }
        $tvRuns = @(GhJson -Arguments @('run','list','--repo',$repo,'--workflow','tv-remote.yml','--commit',$sha,'--branch','main','--event','workflow_dispatch','--limit','1','--json','status,conclusion,url'))
        if ($tvRuns.Count -ne 1 -or $tvRuns[0].status -ne 'completed' -or $tvRuns[0].conclusion -ne 'success') { throw 'TV remote navigation must pass on the release commit before publishing.' }
        $refs = @(GhJson -Arguments @('api',"repos/$repo/git/matching-refs/tags/$Tag"))
        $matching = @($refs | Where-Object ref -eq "refs/tags/$Tag")
        if ($matching.Count -gt 0) {
            $existingSha = $matching[0].object.sha
            if ($matching[0].object.type -eq 'tag') { $object = GhJson -Arguments @('api',"repos/$repo/git/tags/$existingSha"); $existingSha = $object.object.sha }
            if ($existingSha -ne $sha) { throw 'Existing tag points to another commit; publication stopped.' }
        }
        $releases = @(GhJson -Arguments @('api',"repos/$repo/releases?per_page=100"))
        $existing = @($releases | Where-Object { $_.tag_name -eq $Tag -or ($_.draft -and $_.name -eq "AnimeFlix $Tag" -and $_.target_commitish -eq $sha) })
        if ($existing.Count -gt 1) { throw 'Multiple matching releases found; publication stopped.' }
        if ($existing.Count -gt 0 -and -not $existing[0].draft) { throw 'This release is already public; use -CheckOnly to verify it.' }
        if ($existing.Count -eq 0) {
            $assetPaths = @($files | ForEach-Object { Join-Path $folder $_ })
            & "$PSScriptRoot/github.ps1" release create $Tag @assetPaths --repo $repo --target $sha --draft --prerelease --latest=false --title "AnimeFlix $Tag" --notes-file (Join-Path $folder 'RELEASE-NOTES.md')
        }
    }
    if ($CheckOnly) {
        $release = GhJson -Arguments @('api',"repos/$repo/releases/tags/$Tag")
    } else {
        # A draft can have an untagged placeholder until it is published.
        $releases = @(GhJson -Arguments @('api',"repos/$repo/releases?per_page=100"))
        $drafts = @($releases | Where-Object { $_.draft -and ($_.tag_name -eq $Tag -or ($_.name -eq "AnimeFlix $Tag" -and $_.target_commitish -eq $sha)) })
        if ($drafts.Count -ne 1) { throw 'Expected exactly one matching draft.' }
        $release = GhJson -Arguments @('api',"repos/$repo/releases/$($drafts[0].id)")
    }
    if ($release.target_commitish -ne $sha -and -not $CheckOnly) { throw 'Draft target differs from the validated commit.' }
    # Verify GitHub's stored bytes and digests before making the release public.
    foreach ($name in $files) {
        $file = Join-Path $folder $name
        $assets = @($release.assets | Where-Object name -eq $name)
        $digest = 'sha256:' + (Get-FileHash -LiteralPath $file -Algorithm SHA256).Hash.ToLowerInvariant()
        if ($assets.Count -ne 1 -or $assets[0].size -ne (Get-Item -LiteralPath $file).Length -or $assets[0].digest -ne $digest) { throw "Remote asset mismatch: $name. Draft retained." }
    }
    if (-not $CheckOnly) {
        $null = GhJson -Arguments @('api','--method','PATCH',"repos/$repo/releases/$($release.id)",'-f',"tag_name=$Tag",'-F','draft=false','-F','prerelease=true','-f','make_latest=false')
        $release = GhJson -Arguments @('api',"repos/$repo/releases/tags/$Tag")
        if ($release.draft) { throw 'Release is still a draft.' }
    }
    if (-not $release.draft) {
        $ref = GhJson -Arguments @('api',"repos/$repo/git/ref/tags/$Tag")
        $tagSha = $ref.object.sha
        if ($ref.object.type -eq 'tag') { $tagObject = GhJson -Arguments @('api',"repos/$repo/git/tags/$tagSha"); $tagSha = $tagObject.object.sha }
        if ($tagSha -ne $sha) { throw 'Tag does not point to the manifest commit.' }
    }
    Write-Output "Verified both APKs and release files: $($release.html_url)"
} finally { Pop-Location }
