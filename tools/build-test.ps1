param([string]$Profile = $env:WGE_TEST_PROFILE)
$ErrorActionPreference = 'Stop'
if ([string]::IsNullOrWhiteSpace($Profile)) {
    throw 'Pass -Profile or set WGE_TEST_PROFILE to the game instance directory.'
}
$Profile = (Resolve-Path -LiteralPath $Profile).Path
$taskRoot = Split-Path $PSScriptRoot -Parent
Push-Location $taskRoot
try {
    & './gradlew.bat' 'build' '--no-daemon'
    if ($LASTEXITCODE) { throw 'Build or verification failed; the test profile was not changed.' }
    & (Join-Path $PSScriptRoot 'deploy-test-build.ps1') -Profile $Profile
} finally { Pop-Location }
