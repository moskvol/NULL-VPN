#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
url=https://github.com/2dust/AndroidLibXrayLite/releases/download/v26.11.26/libv2ray.aar
curl --fail --location --proto '=https' --tlsv1.2 "$url" -o app/libs/libv2ray.aar.tmp
mv app/libs/libv2ray.aar.tmp app/libs/libv2ray.aar
sha256sum app/libs/libv2ray.aar
printf 'Compare SHA256 with the upstream release digest before installing.\n'
