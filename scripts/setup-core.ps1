$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$dest = Join-Path $root 'app/libs/libv2ray.aar'
$url = 'https://github.com/2dust/AndroidLibXrayLite/releases/download/v26.11.26/libv2ray.aar'
Invoke-WebRequest -Uri $url -OutFile "$dest.tmp"
Move-Item -Force "$dest.tmp" $dest
Get-FileHash $dest -Algorithm SHA256
Write-Host 'Compare SHA256 with the upstream release digest before installing.'
