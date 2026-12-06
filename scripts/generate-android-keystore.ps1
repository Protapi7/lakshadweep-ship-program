param(
    [string]$KeystorePath = "android\release-keystore.jks",
    [string]$Alias = "lakshadweep_ship"
)

Write-Host "Generating Android Upload Keystore at $KeystorePath ..."
if (-not (Get-Command keytool -ErrorAction SilentlyContinue)) {
    Write-Error "keytool (JDK 17+) not found in PATH. You can install Adoptium JDK 17 or run keytool via WSL/GitHub."
    exit 1
}

keytool -genkeypair -v -keystore $KeystorePath -keyalg RSA -keysize 2048 -validity 10000 -alias $Alias

if (Test-Path $KeystorePath) {
    $b64 = [Convert]::ToBase64String([IO.File]::ReadAllBytes((Resolve-Path $KeystorePath)))
    Write-Host "`nBase64 for GitHub Secret ANDROID_KEYSTORE_BASE64 copied to clipboard!"
    Set-Clipboard -Value $b64
}
