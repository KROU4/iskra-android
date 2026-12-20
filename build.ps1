param([switch]$Release)
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
$aar = 'app/libs/core.aar'
$sha = '07457bd11b30a084af6ebda954a5d1dfb954dad8f24e9b3cf23e9a31ab57333a'
if (!(Test-Path $aar)) {
    New-Item -ItemType Directory -Force app/libs | Out-Null
    Invoke-WebRequest 'https://repo.maven.apache.org/maven2/io/github/tdlib-android/core/0.1.6/core-0.1.6.aar' -OutFile $aar
}
if ((Get-FileHash $aar).Hash -ne $sha) { throw 'TDLib checksum mismatch' }
if (!$env:ANDROID_HOME -and (Test-Path "$HOME\Android\Sdk")) { $env:ANDROID_HOME = "$HOME\Android\Sdk" }
$target = if ($Release) { 'assembleRelease' } else { 'assembleDebug' }
& .\gradlew.bat testDebugUnitTest $target lintDebug
if ($LASTEXITCODE) { throw 'Gradle failed' }
if (!$Release) { return }
$dir = Join-Path $HOME '.android\iskra-signing'
$key = Join-Path $dir 'release.p12'
$secret = Join-Path $dir 'password.xml'
if (!(Test-Path $secret) -or !(Test-Path $key)) {
    throw 'Original signing credentials are required for an in-place update'
}
$signer = Join-Path $env:ANDROID_HOME 'build-tools\36.0.0\apksigner.bat'
try {
    $env:ISKRA_SIGNING_PASSWORD = [Net.NetworkCredential]::new('',(Import-Clixml $secret)).Password
    $candidate = 'app/build/outputs/apk/release/Iskra.apk'
    & $signer sign --ks $key --ks-pass env:ISKRA_SIGNING_PASSWORD --out $candidate app/build/outputs/apk/release/app-release-unsigned.apk
    if ($LASTEXITCODE) { throw 'Signing failed' }
    $verification = & $signer verify --verbose --print-certs $candidate
    if ($LASTEXITCODE) { throw 'Verification failed' }
    $original = '1f8a411525b2166b59d2d2f516f03e973367a3699f51bb17588138f47132a2db'
    if (!($verification -match "certificate SHA-256 digest: $original$")) { throw 'Incompatible signing certificate' }
    $metadata = Get-Content app/build/outputs/apk/release/output-metadata.json -Raw | ConvertFrom-Json
    $version = $metadata.elements[0].versionName
    if ($version -notmatch '^\d+\.\d+\.\d+$') { throw 'Invalid version' }
    Copy-Item $candidate "Iskra-$version.apk"
    Copy-Item $candidate Iskra.apk
    Copy-Item "$candidate.idsig" Iskra.apk.idsig
} finally {
    Remove-Item Env:ISKRA_SIGNING_PASSWORD -ErrorAction SilentlyContinue
}
