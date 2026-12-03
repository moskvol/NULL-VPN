# Rebuilding NULL VPN with a modified AndroidLibXrayLite

The NULL VPN project owner grants recipients of the 0.2.1 Alpha APK permission, under the owner's rights in the NULL VPN application code for that release, to use, copy and modify that code as needed to combine it with a modified, interface-compatible version of AndroidLibXrayLite, to rebuild and install the modified combined application, and to reverse-engineer the combined APK as needed to debug those library modifications. This is a limited permission for library replacement and debugging, not a general license of the application. Third-party components retain their own licenses.

## Files and tools

- The GitHub release links the application source archives at the same tag as the APK.
- [AndroidLibXrayLite v26.11.26 corresponding library source](https://github.com/2dust/AndroidLibXrayLite/archive/refs/tags/v26.11.26.tar.gz), including the Go module version/sum files, the library's Android build workflow and its asset-generation script. The [original release page](https://github.com/2dust/AndroidLibXrayLite/releases/tag/v26.11.26) supplies the unmodified AAR and the generated Java binding sources. AAR SHA-256: `7d428665a2c56f6f9beefe3b18e785af1100cc0dc1da39fbfc0691bff7526859`.
- [Corresponding Xray-core revision](https://github.com/XTLS/Xray-core/tree/676eaf66f8f0), identified by the upstream Go module. See [Third-party notices](THIRD-PARTY-NOTICES.md) and the library version's `go.mod` and `go.sum` for dependencies.
- For building the Android app: JDK 17, Gradle 8.9, Android SDK Platform 35 and Build Tools 35.0.0.

## Replace, rebuild and install

1. Obtain the library source above, modify it, and build an interface-compatible AAR using its versioned `.github/workflows/main.yml` (Go, gomobile and Android NDK). To keep the exact rule databases used in this APK, copy the three entries under `assets/` from the original verified AAR into the library source tree before running its bind step; the data sources are identified in the notices.
2. In your release-tag checkout of NULL VPN, save your rebuilt AAR as `app/libs/libv2ray.aar`. Run:

   ```sh
   gradle :app:testDebugUnitTest
   gradle --init-script scripts/arm64.init.gradle :app:assembleDebug
   ```

3. Find the APK in `app/build/outputs/apk/debug/app-debug.apk`. Gradle signs it with your local debug key. If a copy of NULL VPN signed by a different key is installed, Android will not update it in place. Back up the data you need before uninstalling, or use a different application ID for your test build. No project signing key is needed to run your modified build.
