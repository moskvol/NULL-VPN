# Dependencies / license review

This is a preliminary source inventory, not a complete license-compliance attestation. Dependency artifacts and transitive notices could not be downloaded or scanned in the current environment. Review the exact pinned versions and include required license texts and source offers before distributing an APK. No proprietary font or native binary is bundled in this archive.

| Component | Pinned version | License / reference |
|---|---|---|
| Android Gradle Plugin | 8.7.3 | Apache-2.0; https://developer.android.com/build/releases/gradle-plugin |
| Kotlin / Compose compiler plugin | 2.0.21 | Apache-2.0; https://github.com/JetBrains/kotlin |
| Compose BOM | 2024.12.01 | Apache-2.0; https://developer.android.com/develop/ui/compose/bom |
| AndroidX Room / DataStore / WorkManager / Activity / Lifecycle / Core | see app/build.gradle.kts | Apache-2.0; https://github.com/androidx/androidx |
| Kotlin Coroutines | 1.9.0 | Apache-2.0; https://github.com/Kotlin/kotlinx.coroutines |
| ZXing Android Embedded | 4.3.0 | Apache-2.0; https://github.com/journeyapps/zxing-android-embedded |
| AndroidLibXrayLite | v26.11.26 | Verify upstream license and obligations in https://github.com/2dust/AndroidLibXrayLite/tree/v26.11.26; not bundled |
| Xray-core | transitive in AAR | MPL-2.0; https://github.com/XTLS/Xray-core; verify exact bundled version and source distribution obligations |
| JUnit | 4.13.2 | EPL-1.0; https://github.com/junit-team/junit4 |
| JSON-java | 20240303 | Test only; verify license from https://github.com/stleary/JSON-java |
| Ndot | not bundled | Proprietary branding/font assets; use only with permission. |

Project is independently authored for the requester; no official Nothing affiliation. Dot renderer and vector icon are original source code. For upstream license references see also https://github.com/2dust/AndroidLibXrayLite/releases/tag/v26.11.26 and https://xtls.github.io/en/config/inbounds/tun.html.
