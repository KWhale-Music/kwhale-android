---
verified_at: 2026-12-26 (android d7fd983 · branch refactor/m3-compose-widget-rust · baseline 0.1.32+)
owns: kwhale-android/
breaks_if: меняются модульная структура, правила подписи APK или команды Gradle-проверок
layer: repo
doc_type: router
---

# AGENTS.md — kwhale-android (`0.1.32+`)

Активный Android-клиент (Kotlin 2.1, Compose M3 Expressive, Media3 `1.7.1`, Glance `1.2.0` `SizeMode.Exact`, OkHttp direct без Retrofit, Keystore AES-GCM, Rust `/v1` parity).  
Старые pre-0.1.32 RE-артефакты перенесены в `docs/archive/` и исключены из индекса.

## Документация и навигация

- **Слой 1 (карточки подсистем и авто-карта):** `../agent/knowledge/android/*.md` · `../agent/knowledge/maps/android-modules.md` · `../agent/knowledge/symptoms.md`
- **Контракт `/v1`:** `api/openapi.yaml` · `kwhale-dev trace <route>` · `RustContractTest`
- **Инструменты:** `kwhale-dev subsystem android-network|android-player|android-ui-widget` · `kwhale-dev symbol <Name>`

## Команды проверки (с лимитом воркеров)

```bash
./gradlew :core:network:test :core:player:test :core:design:test :app:testDebugUnitTest --no-daemon -Dorg.gradle.workers.max=2
```

После изменений в контракте/модулях/экранах прогоняй `kwhale-dev targets` → обнови доки / `kwhale-dev rebuild-maps` → `kwhale-dev verify`.

## Подпись и релизы APK (обязательно)

- Начиная с `v0.1.27` (`versionCode 37`), все релизные APK (GitHub Releases, `/v1/app-release/*`, `release/android/kwhale-client.apk`) используют единую **release-подпись** (`release.yml` / `APPS_*`).
- Переподписывать релизный APK debug-ключом (`debug.keystore`) запрещено: на сервер и в `release/` выкладывается побайтово тот же `app-release.apk`, что опубликован в GitHub Releases по тегу `v*`.
- Проверка подписи и выравнивания перед выкладкой обязательна (`apksigner verify` / `zipalign -c 4`).

<!-- gh-ship:start -->
## Git & GitHub Workflow (обязательно для всех агентов)

- **Репозиторий:** `KWhale-Music/kwhale-android` (`origin`).
- **Правило завершения задачи:** перед тем как считать задачу закрытой, прогнать проверки/тесты, проверить `git status`, сделать осмысленный `git commit` и `git push` в `origin` (если пользователь не просил локальный коммит без пуша).
- **Секреты:** никогда не коммитить `.env`, `secrets.env`, ключи подписи (`*.jks`) и дампы БД (`*.dump`); на репозитории стоит `pre-push` hook.
<!-- gh-ship:end -->
