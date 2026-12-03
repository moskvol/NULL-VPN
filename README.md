# NULL VPN 0.2.1 Alpha

Нативный VPN-клиент для Android 10+ на Kotlin и Jetpack Compose с интерфейсом в стиле Nothing OS. Серверы и подписки не входят в проект.

В версии 0.2.1 можно выбирать между TCP и HTTPS-проверкой задержки, менять адрес HTTPS-проверки, добавлять плитку быстрых настроек и управлять подключением из уведомления. Smart Connect и Smart Switch по-прежнему используют HTTPS через Xray. Приложение NULL Probe собирается отдельно и используется для диагностики.

**Статус:** экспериментальная версия исходников. Тестовый APK для ARM64 собран, подпись проверена, все 8 модульных тестов прошли. Работа VPN на устройстве не проверена. Не используйте для чувствительного трафика. Kill Switch не реализован; при переподключении трафик может идти напрямую.

## Сборка

Нужны JDK 17, Gradle 8.9, Android SDK Platform 35 и Build Tools 35.0.0. Gradle Wrapper не включён.

На Windows загрузите Xray с помощью `powershell -NoProfile -File .\scripts\setup-core.ps1`; на Linux: `bash scripts/setup-core.sh`. Перед сборкой проверьте SHA-256 AAR по официальному релизу.

```sh
gradle :app:testDebugUnitTest :app:assembleDebug :probe:assembleDebug
```

- Основное приложение: `app/build/outputs/apk/debug/app-debug.apk`
- Диагностическое приложение: `probe/build/outputs/apk/debug/probe-debug.apk`

[Архитектура](ARCHITECTURE.md) · [Зависимости и лицензии](LICENSES.md) · [Заметки к версии](RELEASE-NOTES.md) · [Уведомления о библиотеках](THIRD-PARTY-NOTICES.md) · [Пересборка с изменённой библиотекой](RELINKING.md)

Нативная библиотека Xray, оригинальный шрифт Ndot, файлы подписи и локальные настройки не входят в репозиторий. NULL VPN не связан с Nothing.
