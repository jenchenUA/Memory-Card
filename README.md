# Memory Card

_Робоча назва проєкту — SaveShelf (репозиторій, `applicationId` `ua.jenchen.saveshelf`, Kotlin-пакети)._

Android-додаток для синхронізації збережень емуляторів між пристроями (Google Drive) з UI «полиці з картриджами».

**Поточний стан: етап 4** — ручна синхронізація через Google Drive: кнопки «⬆ Відправити» / «⬇ Забрати», статус кожного збереження, вирішення конфліктів (залишити локальне або хмарне). Перед будь-яким перезаписом — резервна копія; синхронізація ніколи нічого не видаляє. SaveShelf бачить лише власну приховану теку в Drive (`drive.appdata`).

## Модулі

| Модуль | Що всередині |
|---|---|
| `:app` | Application (Hilt), `MainActivity`, тема, flavors `play` / `sideload` |
| `:core:model` | Чисті Kotlin-моделі: профілі емуляторів, кандидати шляхів, результати перевірок |
| `:core:files` | `FileAccess` + реалізації: `SafFileAccess`, `AllFilesAccess`, `ShizukuFileAccess` (заглушка) |
| `:core:testing` | `FakeFileAccess`, `FakeCloudProvider` для unit-тестів |
| `:core:database` | Room: джерела, ігри, збереження, версії (схеми й міграції в `core/database/schemas`) |
| `:core:sync` | Чистий Kotlin: інтерфейс `CloudProvider`, граф версій, `SyncDecider` (таблиця L/B/R) |
| `:data:emulators` | Каталог `assets/emulator_profiles.json`, пошук встановлених емуляторів, читання `retroarch.cfg`, `SaveCandidateProbe`, `FolderScanner` |
| `:data:saves` | Сканер збережень, визначення ігор (RetroArch / Dolphin / PPSSPP / PARAM.SFO), хеші |
| `:data:cloud` | `DriveCloudProvider` (Drive REST v3, appDataFolder), авторизація через Google Identity `AuthorizationClient` |
| `:data:sync` | `SyncEngine` (відправити / забрати / вирішити конфлікт), пакування в blob, резервні копії, перевірка стабільності файлу |
| `:feature:setup` | Майстер вибору тек збережень |
| `:feature:library` | Бібліотека: збереження, згруповані по консолях |
| `:feature:spike` | Діагностика доступу (меню бібліотеки) і експорт звіту |

## Збірка

Потрібен JDK 17+ (підходить вбудований JBR з Android Studio) і Android SDK Platform 37.

```bash
./gradlew assemblePlayDebug
```

```bash
./gradlew assembleSideloadDebug
```

```bash
./gradlew test lint
```

- **sideload** (за замовчуванням) — SAF + «Доступ до всіх файлів». Саме його публікуємо в GitHub Releases для [Obtainium](#встановлення-через-obtainium).
- **play** — лише SAF, без `MANAGE_EXTERNAL_STORAGE`. Лишається в коді на майбутнє, не публікується (`applicationId` із суфіксом `.play`).
- Debug-збірки мають суфікс `.debug` і ставляться поруч із релізом з Obtainium.

## Встановлення через Obtainium

[**➕ Додати в Obtainium**](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/jenchenUA/Memory-Card) — або в Obtainium → Add App → `https://github.com/jenchenUA/Memory-Card`.

APK також можна завантажити вручну зі сторінки [Releases](https://github.com/jenchenUA/Memory-Card/releases). Сертифікат підпису (SHA-256):

```
19:87:58:7F:00:D2:2B:DD:17:23:B8:B7:6F:3E:BE:13:F2:5D:8C:CD:08:58:E4:E0:F1:F4:21:E5:91:94:F0:6A
```

[Політика конфіденційності](PRIVACY.md) · Релізи публікує GitHub Actions ([release.yml](.github/workflows/release.yml)) за тегом `vX.Y.Z`.

## Як пройти spike на пристрої

1. Встанови на телефон 1+ емулятор з каталогу (RetroArch, PPSSPP, DuckStation, Dolphin, NetherSX2, Citra/Lime3DS, melonDS) і пограй, щоб з'явилось хоча б одне збереження.
2. Встанови **sideload**-збірку (вона перевіряє всі методи доступу):
   ```bash
   ./gradlew installSideloadDebug
   ```
3. Відкрий SaveShelf. Для кожного знайденого емулятора видно кандидати шляхів і результат кожного методу: ✓ N файлів / — нема / 🔒 немає доступу / 🚫 не підтримується.
4. Натисни **«Надати»** біля «All files» → увімкни дозвіл → повернись.
5. Для шляхів, де SAF показує 🔒, натисни **«Надати доступ до цієї теки»** — picker відкриється одразу в потрібному місці.
6. Якщо збереження лежать деінде — **«Довільна тека» → «Обрати теку»**.
7. Натисни **«Поділитися»** (іконка вгорі) → надішли `.md` і `.json` собі (Telegram / Drive). Назва файлу: `spike-report-<пристрій>-api<N>-<дата>`.
8. Повтори на інших пристроях/версіях Android. Звіти клади в `docs/spike-reports/` — з них складемо матрицю «емулятор × Android × спосіб доступу» і оновимо `verification` у каталозі.

> Щоб перевірити, як поводиться варіант для Google Play, постав також `installPlayDebug`: там «All files» буде «🚫 недоступно в цій збірці».

## Відомі обмеження етапу 1

- Shizuku / root не реалізовано (Фаза 3) — `Android/data/...` на Android 11+ буде «🚫 / 🔒».
- Шляхи в каталозі здебільшого `unverified` — їх має підтвердити spike.
- RetroArch з `savefile_directory = default` зберігає `.srm` поруч із ROM — такі теки треба вказати через «Довільну теку».
