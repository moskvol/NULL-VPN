# Test report · 2026-12-02

## Executed locally

`bash scripts/test-parser.sh` — compiled the real `Links.kt` Kotlin source with the standalone JVM Kotlin compiler, ran the smoke suite against reserved fictitious endpoints (`example.invalid`, `2001:db8::1`). No network requests or real VPN credentials were used.

```
PASS VLESS UUID and port
PASS REALITY parameters and region
PASS XHTTP path and percent decoding
PASS Trojan password
PASS Reject malformed UUID
PASS Reject insecure TLS
PASS Reject unknown parameter
PASS Reject incomplete REALITY
PASS Reject duplicate parameters
PASS Base64 and UTF8
PASS Unknown geography
PASS Flag code
PASS IPv6 endpoint
13 passed
```

## Not executed

- Gradle build, Android compilation, `ConfigTest` JUnit tests, APK signing or install: no Gradle/Android SDK in environment; GitHub/Google/Gradle DNS lookup failed.
- Import live HTTPS subscription or real REALITY connection, Android TUN forwarding, IP change, DNS/IPv6/UDP, always-on/lockdown, battery behavior, foreground/background, network handover, split tunneling, QR, themes, animations and localization: no Android device/emulator or authorized test config supplied.
- Full security audit, leak test, app signing, performance, license and ABI/16 KB compatibility checks: not completed.

Standalone tests do **not** certify the Android app compiles or that VPN traffic is correctly routed. No APK was generated. See README for building and the CI workflow, and ARCHITECTURE for outstanding implementation and privacy limitations.

Static checks: Android XML parsed successfully; shell scripts passed bash -n. These checks do not validate Android compilation.
