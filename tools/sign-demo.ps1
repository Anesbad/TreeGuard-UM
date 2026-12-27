# Sign locally with the current Windows user's demo key. Do not distribute the key or password.
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$keys = Join-Path $HOME '.android\TreeGuardUM'
$out = Join-Path $root 'demo-apk'
$jdk = $env:JAVA_HOME
if (!$jdk) { $jdk = 'C:\Program Files\Android\Android Studio\jbr' }
$sdk = $env:ANDROID_HOME
if (!$sdk) { $sdk = Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
$signer = Join-Path $sdk 'build-tools\36.0.0\apksigner.bat'
$unsigned = Join-Path $root 'app\build\outputs\apk\release\app-release-unsigned.apk'
if (!(Test-Path $unsigned)) { throw 'Build :app:assembleRelease first.' }
New-Item -ItemType Directory -Force -Path $out,$keys | Out-Null
$store = Join-Path $keys 'demo.p12'
$password = Join-Path $keys 'demo.dpapi'
$apk = Join-Path $out 'TreeGuard-UM-signed.apk'
try {
    if (!(Test-Path $password)) {
        if (Test-Path $store) { throw 'Restore the encrypted password for the existing demo key.' }
        $bytes = New-Object byte[] 32
        [System.Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
        ConvertTo-SecureString ([Convert]::ToBase64String($bytes)) -AsPlainText -Force |
            ConvertFrom-SecureString | Set-Content -LiteralPath $password
    }
    $secret = Get-Content -LiteralPath $password | ConvertTo-SecureString
    $env:TREEGUARD_SIGN_PASS = [System.Net.NetworkCredential]::new('', $secret).Password
    if (!(Test-Path $store)) {
        & "$jdk\bin\keytool.exe" -genkeypair -keystore $store -storetype PKCS12 -alias demo -keyalg RSA -keysize 3072 -validity 3650 -dname 'CN=TreeGuard UM Demo' -storepass:env TREEGUARD_SIGN_PASS
        if ($LASTEXITCODE) { throw 'Demo key generation failed.' }
    }
    & $signer sign --v4-signing-enabled false --ks $store --ks-key-alias demo --ks-pass env:TREEGUARD_SIGN_PASS --out "$apk.new" $unsigned
    if ($LASTEXITCODE) { throw 'Signing failed.' }
    & $signer verify --verbose --print-certs "$apk.new"
    if ($LASTEXITCODE) { throw 'Verification failed.' }
    if (Test-Path $apk) { Copy-Item -LiteralPath $apk -Destination "$apk.previous" -Force }
    Move-Item -LiteralPath "$apk.new" -Destination $apk -Force
    Get-FileHash -Algorithm SHA256 -LiteralPath $apk | Format-List
} finally {
    Remove-Item Env:TREEGUARD_SIGN_PASS -ErrorAction SilentlyContinue
}
