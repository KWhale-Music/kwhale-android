<div align="center">

[English](README.md) | **Русский**

<br/>

<img src="docs/images/cover.png" alt="KWhale for Android" width="100%"/>

# KWhale for Android

**Современный музыкальный плеер для вашего self-hosted музыкального сервера.**

[![License: AGPL-3.0](https://img.shields.io/badge/license-AGPL--3.0-blue.svg)](LICENSE)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.1-7F52FF.svg)](https://kotlinlang.org/)
[![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4.svg)](https://developer.android.com/jetpack/compose)
[![minSdk](https://img.shields.io/badge/minSdk-31-green.svg)](#)
[![CI](https://github.com/KWhale-Music/kwhale-android/actions/workflows/ci.yml/badge.svg)](https://github.com/KWhale-Music/kwhale-android/actions/workflows/ci.yml)

</div>

Нативный Android-клиент для [KWhale Server](https://github.com/KWhale-Music/kwhale-server),
написанный с нуля на **Jetpack Compose + Material 3**. Полная система тем
(тёмная / светлая / AMOLED / Monet + 129 акцентов), фоновое воспроизведение через Media3,
оффлайн-загрузки, виджет на рабочий стол и шеринг-ссылки, открывающиеся прямо в приложении.

## Возможности

- **Material 3 во всём** — динамические цвета (Monet), чёрный AMOLED, 129 акцентов,
  тёмная / светлая / системная темы, M3 Expressive `LoadingIndicator`, процедурные обложки
  на Compose Canvas и нативная поддержка AVIF (API 31+).
- **Воспроизведение** — AndroidX Media3 `MediaSessionService`: фон, шторка уведомлений
  (с быстрым лайком), управление с lock-screen, плавное перелистывание треков через
  `HorizontalPager` + `graphicsLayer`, очередь, тексты песен, Smart Shuffle
  (`/v1/recommendations/shuffle` с мгновенным оффлайн-фолбэком), качество стриминга/кэша
  WebM Opus (`AUTO` / `high` / `normal` / `low` / `original`), предзагрузка 10–15 с на
  3 трека вперёд и ретрай потока `X-Bypass-Edge`.
- **Diff-синк и оффлайн-загрузки** — быстрая инкрементальная синхронизация по `/v1/library/revision`,
  загрузки на WorkManager (включая «Скачать всё» с выбором Opus-профиля; воспроизведение
  локальных файлов устойчиво к смене URL сервера, так как привязано к remote ID).
- **Профиль и автообновление** — редактирование профиля (`displayName`, `email`, смена пароля)
  и in-app обновление APK с того же origin (`/v1/app-release/*`).
- **Виджет** — мини-плеер на Glance, следующий M3-теме.
- **Шеринг** — шеринг треков/альбомов/исполнителей, deep links
  `kwhale://track|album|artist|share`, шторка входящего трека.
- **Безопасность** — single-origin API-клиент (`HostPolicyInterceptor` блокирует сторонние
  хосты), Bearer JWT с refresh-on-401, переживающим обрывы сети, токены в каноническом
  `SharedPreferences` (с резервным `EncryptedSharedPreferences` для надёжности Keystore),
  cleartext только для loopback / debug-сборок.

## Скриншоты

<div align="center">
<img src="docs/images/screens-home.png" alt="Главная" width="48%"/>
<img src="docs/images/screens-library.png" alt="Библиотека" width="48%"/>
</div>

## Быстрый старт

```bash
git clone https://github.com/KWhale-Music/kwhale-android.git
cd kwhale-android
export JAVA_HOME=<jdk-17> ANDROID_HOME=<android-sdk>

# debug-сборка
./gradlew :app:assembleDebug

# release-сборка (R8 + resource shrinking → ~11 МБ APK)
./gradlew :app:assembleRelease

# тесты сетевого слоя (при ограниченной RAM — без демона и max 2 workers)
./gradlew :core:network:testDebugUnitTest --no-daemon -Dorg.gradle.workers.max=2
```

Готовые APK — в [GitHub Releases](https://github.com/KWhale-Music/kwhale-android/releases).

Указать свой сервер: **Настройки → URL сервера** или задать дефолт для debug-сборки в
(gitignored) `local.properties`:

```properties
API_BASE_URL=http://<your-lan-host>:19001/v1
```

Release-сборка по умолчанию ходит на `https://music.dueattendant149.org/v1` и переключается
на любой инстанс KWhale прямо в UI.

## Конфигурация

| Что | Где | Примечания |
|---|---|---|
| Debug API URL | `API_BASE_URL` в `local.properties` | дефолт `http://10.0.2.2:19001/v1` (эмулятор) |
| Release API URL | выбор сервера в приложении | дефолт `https://music.dueattendant149.org/v1` |
| Release-подпись | `APPS_*` в `~/.gradle/gradle.properties` | стандартный release-keystore |
| Сетевая безопасность | `res/xml/network_security_config.xml` | в release — только HTTPS; debug-сборки разрешают cleartext для LAN-dev-хостов |

## Архитектура

```
app/            — Compose-экраны, плеер (Media3), загрузки, виджет, WorkManager
core:model      — доменные модели (Track, Album, Artist, Playlist)
core:design     — KwhaleTheme (M3), 129 акцентов, шрифты
core:network    — KwhaleApi, ApiClient (single-origin), TokenStore, DTO
core:player     — PlaybackState (состояние плеера)
api/            — OpenAPI 3.1 контракт KWhale Core v1 (+ mock)
```

## Статус

Бета — версия `0.1.27` (`versionCode 37`).

## Лицензия

[AGPL-3.0](LICENSE) — те же условия, что у сервера.

Исключение — шрифты **VK Sans**: они не покрываются AGPL и остаются собственностью их
владельцев; это заменяемые дизайн-ассеты.

## Благодарности

UI вдохновлён **VK X**. Спасибо за визуальный язык и набор шрифтов.
