# AGENTS.md — kwhale-android

## Подпись и релизы APK

- Начиная с `v0.1.27` (`versionCode 37`), все релизные APK (GitHub Releases, серверный in-app апдейтер `/v1/app-release/*`, `release/android/kwhale-client.apk`) используют единую **release-подпись** из GitHub Actions (`release.yml`, ключ из секретов `APPS_KEYSTORE_BASE64` / локальные `APPS_*`).
- Переподписывать релизный APK debug-ключом (`sharedDebug` / `debug.keystore`) запрещено: на сервер и в `release/` выкладывается побайтово тот же `app-release.apk`, что опубликован в GitHub Releases по тегу `v*`.
- Проверка подписи и выравнивания перед выкладкой обязательна (`apksigner verify` / `zipalign -c 4`).

<!-- gh-ship:start -->
## Git & GitHub Workflow (обязательно для всех агентов)

- **Репозиторий:** `KWhale-Music/kwhale-android` (`origin`).
- **Правило завершения задачи:** перед тем как считать задачу закрытой, прогнать проверки/тесты, проверить `git status`, сделать осмысленный `git commit` и `git push` в `origin`.
- **Секреты:** никогда не коммитить `.env`, `secrets.env`, ключи подписи (`*.jks`) и дампы БД (`*.dump`); на репозитории стоит `pre-push` hook.
- **Релизы/публикация:** все изменения фиксируются на GitHub; крупные бинарники (`.apk`, `.flatpak`) — только через GitHub Releases по тегу `v*`.
<!-- gh-ship:end -->
