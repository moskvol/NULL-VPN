# NULL VPN 0.2.0-alpha — update

**Status:** source update, no built APK. Android compilation and on-device testing are pending. Do not rely on this alpha for sensitive traffic. No server or subscription is supplied.

## Changes
- Reworked home and shared cards/navigation, localized vector power control, compact ring, no map. The original dot renderer remains; no Ndot font file is redistributed. Other screens retain their existing layouts and shared theme.
- Smart Connect is opt-in. Before starting the tunnel it measures at most 12 enabled candidates (previous latency/favorites affect shortlist), chooses the lowest successful measured latency, and falls back to the currently selected configuration if none succeeds. This measures HTTPS latency through the core, not bandwidth. A manual selection during an active connection bypasses the initial auto-selection. Native calls may block cancellation until they return.
- Smart Switch is opt-in. Checks the active core approximately every 30 seconds; on core/probe error chooses a different measured candidate, max 3 switches per start, and never marks it connected before a successful probe. This is not a kill switch: traffic may be direct between tunnels. Split tunneling is respected. Manual cancellation is still possible, subject to native call completion.
- Home-screen widget (standard Android RemoteViews, Nothing-inspired, not a Nothing system widget): status, latency, opening app, start/stop if VPN permission was granted. If no server has been selected, open the app and select one first.
- NULL Probe is a separate APK with a different UID because the VPN app excludes its own UID. Install both. If split tunneling is 'only', add NULL Probe; if 'except', remove it from exclusions; reconnect. Probe tests use Android's active Network and reject changes during measurement. VPN detection identifies a VPN transport, not its provider; disconnect other VPNs before testing. Baseline IP is stored locally only after an explicit request; clear it with the button. Public IP via api64.ipify.org; matching baseline is a warning, a different IP is not proof of no leaks.
- Native Speedtest uses Cloudflare Network Quality HTTPS endpoints with a user-entered authorization token (not stored, never logged); documented requirement as of Nov 30 2026. Up to 5 MB down and 2 MB up per run, approximately, excluding overhead. Browser alternative requires no token in this app. If endpoint rejects a token or connection, no fabricated results. Upload may be unavailable; download shown independently. Browser must be included in VPN rules.
- Leak Test opens ipleak.net and dnsleaktest.com in a browser included in VPN; compare direct and VPN measurements. No automatic DNS/WebRTC leak verdict; no guaranteed protection. Third-party sites receive the network requests/IP. Native probe deliberately does not pretend to be a full leak test.
- Previous import v1/v2 fixes included. Database schema unchanged; APK package stays space.nullvpn.app. Build with same debug signing key to retain app data.

## Build and install
From the existing Windows project root (after applying Install-Update.ps1):

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug :probe:assembleDebug
$adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
& $adb install -r .\app\build\outputs\apk\debug\app-debug.apk
& $adb install -r .\probe\build\outputs\apk\debug\probe-debug.apk
```

A clean checkout needs the Xray AAR from scripts/setup-core.ps1, independently verified against upstream. Existing local AAR, wrapper, SDK config and font assets are preserved by the update installer. No SDK or Gradle reinstallation needed.

## Validation performed
- JVM smoke tests of the existing URI parser: 13/13 passed.
- XML well-formedness and source/patch checks; see TEST-0.2.md.
- Not performed: Android Gradle build, device tests, actual VLESS sessions, widget interaction, live endpoint tests, DNS leak validation. SDK/Gradle unavailable here; no test subscription was provided.

References: https://developers.cloudflare.com/network-quality/reference/measurement-endpoints/ ; https://ipleak.net/ ; https://dnsleaktest.com/ ; https://www.ipify.org/ .
