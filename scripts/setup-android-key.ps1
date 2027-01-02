# PC Connector - One-time Android APK Signing Key Setup
# Run this on your Windows laptop in PowerShell:
#   powershell -ExecutionPolicy Bypass -File scripts\setup-android-key.ps1

$ErrorActionPreference = "Stop"

$KeyFile = Join-Path $PSScriptRoot "..\pcconnector-release.jks"
$Alias = "pcconnector"

if (-not (Get-Command keytool -ErrorAction SilentlyContinue)) {
    Write-Host "ERROR: Java keytool not found. Install Java JDK 17 first (https://adoptium.net/)." -ForegroundColor Red
    exit 1
}

$PwdPlain = Read-Host "Enter a new password to protect your APK signing key (remember this!)"
if ([string]::IsNullOrWhiteSpace($PwdPlain) -or $PwdPlain.Length -lt 6) {
    Write-Host "Password must be at least 6 characters." -ForegroundColor Red
    exit 1
}

if (Test-Path $KeyFile) {
    Write-Host "Keystore already exists at: $KeyFile" -ForegroundColor Yellow
} else {
    keytool -genkeypair -v -keystore $KeyFile -alias $Alias -keyalg RSA -keysize 2048 -validity 10000 -storepass $PwdPlain -keypass $PwdPlain -dname "CN=PC Connector, O=Saied Ahammad, C=BD"
}

$Bytes = [System.IO.File]::ReadAllBytes($KeyFile)
$Base64 = [System.Convert]::ToBase64String($Bytes)
$Base64 | Set-Clipboard

Write-Host ""
Write-Host "==========================================================" -ForegroundColor Cyan
Write-Host " DONE! Base64 key is ALREADY COPIED to your clipboard!" -ForegroundColor Green
Write-Host "==========================================================" -ForegroundColor Cyan
Write-Host "Now open GitHub:" -ForegroundColor White
Write-Host "  SaiedAhammad/Pc-Connector -> Settings -> Secrets and variables -> Actions -> New repository secret" -ForegroundColor Yellow
Write-Host ""
Write-Host "Add these 4 secrets (exact names):" -ForegroundColor White
Write-Host "  1) ANDROID_KEYSTORE_BASE64    -> Press Ctrl+V (already copied!)" -ForegroundColor Cyan
Write-Host "  2) ANDROID_KEYSTORE_PASSWORD  -> $PwdPlain" -ForegroundColor Cyan
Write-Host "  3) ANDROID_KEY_ALIAS          -> $Alias" -ForegroundColor Cyan
Write-Host "  4) ANDROID_KEY_PASSWORD       -> $PwdPlain" -ForegroundColor Cyan
Write-Host ""
Write-Host "KEEP $KeyFile SAFE (do NOT upload it to GitHub repo!)." -ForegroundColor Yellow
