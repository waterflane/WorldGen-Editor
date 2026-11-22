param([string]$Profile = $env:WGE_TEST_PROFILE, [switch]$ValidateOnly)
$ErrorActionPreference = 'Stop'
if ([string]::IsNullOrWhiteSpace($Profile)) {
    throw 'Pass -Profile or set WGE_TEST_PROFILE to the game instance directory.'
}
$taskRoot = Split-Path $PSScriptRoot -Parent
$taskProperties = Get-Content -LiteralPath (Join-Path $taskRoot 'gradle.properties')
if ($taskProperties -notcontains 'mod_version=0.4.0-b1' -or $taskProperties -notcontains 'minecraft_version=1.21.1' -or $taskProperties -notcontains 'enabled_platforms=neoforge') { throw 'Expected WGE 0.4.0-b1 for Minecraft 1.21.1 NeoForge.' }
$taskSource = Join-Path $taskRoot 'release/worldgen-editor-neoforge-0.4.0-b1.jar'
if (!(Test-Path -LiteralPath $taskSource -PathType Leaf)) { throw 'Run the checked release build first.' }
$taskProfile = (Resolve-Path -LiteralPath $Profile).Path
$taskMods = Join-Path $taskProfile 'mods'
if (!(Test-Path -LiteralPath $taskMods -PathType Container)) { throw 'The profile mods directory does not exist.' }
$taskLog = Join-Path $taskProfile 'logs/latest.log'
if (!(Test-Path -LiteralPath $taskLog -PathType Leaf)) { throw 'Start the NeoForge instance once so its Minecraft/loader version can be verified.' }
$taskGame = [regex]::Match((Get-Content -LiteralPath $taskLog -Raw), '\bNeoForge mod loading, version ([0-9.]+), for MC ([0-9.]+)')
if (!$taskGame.Success -or $taskGame.Groups[1].Value -notmatch '^21\.1\.\d+$' -or [version]$taskGame.Groups[1].Value -lt [version]'21.1.230' -or $taskGame.Groups[2].Value -ne '1.21.1') { throw 'Deployment requires Minecraft 1.21.1 and NeoForge 21.1.230 or later in the 21.1 series; the profile was not changed.' }
function Read-WgeMetadata([string]$Path) {
    $taskZip = [IO.Compression.ZipFile]::OpenRead($Path)
    try {
        $taskEntry = $taskZip.GetEntry('META-INF/mods.toml')
        if (!$taskEntry) { $taskEntry = $taskZip.GetEntry('META-INF/neoforge.mods.toml') }
        if (!$taskEntry) { return $null }
        $taskReader = [IO.StreamReader]::new($taskEntry.Open())
        try { $taskText = $taskReader.ReadToEnd() } finally { $taskReader.Dispose() }
        $taskOwners = @([regex]::Matches($taskText, '(?ms)^\s*\[\[mods\]\]\s*$(.*?)(?=^\s*\[|\z)') | ForEach-Object {
            $taskOwner = [regex]::Match($_.Groups[1].Value, '(?m)^\s*modId\s*=\s*"([^"]+)"')
            if ($taskOwner.Success) { $taskOwner.Groups[1].Value }
        })
        if ($taskOwners -contains 'worldgen_editor') {
            if (@($taskOwners | Where-Object { $_ -ne 'worldgen_editor' }).Count) { throw "Cannot replace a combined WGE/addon jar safely: $Path" }
            return $taskText
        }
    } finally { $taskZip.Dispose() }
    return $null
}
$taskMetadata = Read-WgeMetadata $taskSource
if (!$taskMetadata -or $taskMetadata -notmatch 'versionRange\s*=\s*"\[1\.21\.1\]"' -or $taskMetadata -notmatch '(?m)^\s*modId\s*=\s*"neoforge"') { throw 'Release jar has the wrong Minecraft version or loader.' }
$taskTarget = Join-Path $taskMods 'worldgen-editor-neoforge-0.4.0-b1.jar'
$taskExisting = @(Get-ChildItem -LiteralPath $taskMods -File -Filter '*.jar' | Where-Object { Read-WgeMetadata $_.FullName })
if ((Test-Path -LiteralPath $taskTarget) -and $taskExisting.FullName -notcontains $taskTarget) { throw 'The target filename belongs to another mod; refusing replacement.' }
if ($ValidateOnly) { Write-Output 'Validated Minecraft 1.21.1 NeoForge and WGE 0.4.0-b1; no files changed.'; return }
$taskBackups = Join-Path $taskRoot ('build/test-profile-backups/' + (Get-Date -Format 'yyyyMMdd-HHmmss-fff'))
$taskPending = Join-Path $taskMods ('wge-' + [guid]::NewGuid().ToString() + '.pending')
try {
    Copy-Item -LiteralPath $taskSource -Destination $taskPending
    $taskExpected = (Get-FileHash -LiteralPath $taskSource -Algorithm SHA256).Hash
    if ((Get-FileHash -LiteralPath $taskPending -Algorithm SHA256).Hash -ne $taskExpected) { throw 'Staged jar checksum mismatch.' }
    if ($taskExisting.Count) {
        New-Item -ItemType Directory -Path $taskBackups -Force | Out-Null
        foreach ($taskPrevious in $taskExisting) { Copy-Item -LiteralPath $taskPrevious.FullName -Destination (Join-Path $taskBackups $taskPrevious.Name) }
        foreach ($taskPrevious in $taskExisting) { Remove-Item -LiteralPath $taskPrevious.FullName }
    }
    Move-Item -LiteralPath $taskPending -Destination $taskTarget
} catch {
    foreach ($taskPrevious in $taskExisting) {
        $taskBackup = Join-Path $taskBackups $taskPrevious.Name
        if ((Test-Path -LiteralPath $taskBackup) -and !(Test-Path -LiteralPath $taskPrevious.FullName)) { Copy-Item -LiteralPath $taskBackup -Destination $taskPrevious.FullName }
    }
    throw
} finally { if (Test-Path -LiteralPath $taskPending) { Remove-Item -LiteralPath $taskPending } }
Write-Output "Installed WGE 0.4.0-b1: $taskTarget"
Write-Output "SHA256: $taskExpected"
if ($taskExisting.Count) { Write-Output "Previous WGE jars backed up: $taskBackups" }
