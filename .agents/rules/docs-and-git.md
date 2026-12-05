---
trigger: always_on
description: Always update bilingual docs, run checks/build, and push project changes to Git
---

# Обновление документации и Git после изменений

После любых изменений в коде или ресурсах мода ScriptCraft:
1. **Документация и версия:** обнови документацию в `docs/` (`docs/data/syntax.js`, `docs/start.html`, `docs/index.html`, `docs/examples.html`, `docs/assets/app.js`, `docs/data/code_i18n.js`) на русском (`ru`) и английском (`en`) без кириллицы в `en:`-полях и без непереведённых комментариев, затем проверь командой `node docs/check.js`.
2. **Сборка:** проверь проект полной сборкой `.\gradlew.bat build --console=plain` (должно завершиться с `BUILD SUCCESSFUL`).
3. **Git commit & push:** добавь в индекс только файлы проекта (`src/`, `docs/`, `gradle.properties`, `.agents/`), **не добавляя** приватные/временные файлы вроде `unionmc_scprp/`, `unionmc_scprp_src/`, `client_log.txt`, `server_log.txt`, `crash.txt` и локальных `.sc`/`.json` в корне, затем выполни `git commit` и `git push origin main`.
