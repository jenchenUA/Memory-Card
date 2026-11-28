# Політика конфіденційності Memory Card

_Діє з 28 листопада 2026 року. English version below._

Memory Card синхронізує збереження ваших емуляторів між вашими пристроями через **ваш власний** Google Drive. У застосунку немає власних серверів, реклами, аналітики чи звітів про збої.

## Які дані обробляються і де

| Що | Де зберігається | Навіщо |
|---|---|---|
| Файли збережень, які ви обрали в майстрі тек | Ваш Google Drive, прихована тека застосунку (`appDataFolder`) | Синхронізація між вашими пристроями |
| Назва гри, емулятор, шлях до файлу всередині теки збережень, розмір, хеш вмісту | Там само, як опис кожного збереження | Щоб інший пристрій знав, куди покласти файл, і міг виявити конфлікт |
| Модель пристрою й випадковий ідентифікатор установлення (наприклад, «AYN Odin3 · 1a2b3c4d») | Там само, у кожній версії збереження | Щоб у діалозі конфлікту було видно, з якого пристрою версія |
| Резервні копії файлів перед заміною чи видаленням | Лише на пристрої, у приватній пам'яті застосунку | Щоб зміни й видалення можна було скасувати |
| Список тек, ігор і збережень, налаштування | Лише на пристрої | Робота застосунку |
| API-ключ SteamGridDB (якщо ви його ввели) | Лише на пристрої, у приватних налаштуваннях | Пошук обкладинок |

## Доступ до Google Drive

Memory Card просить лише дозвіл `drive.appdata`. Він дає доступ **тільки** до прихованої теки самого застосунку: застосунок не бачить і не може змінити ваші інші файли в Drive. Ви можете відкликати доступ у застосунку (⋮ → «Відключити Google Drive») або в налаштуваннях облікового запису Google.

## Мережеві запити до третіх сторін

- **Google** (`googleapis.com`): вхід і Google Drive, як описано вище.
- **SteamGridDB** (`steamgriddb.com`): лише якщо ви ввели свій API-ключ. Надсилаються назви ігор (для пошуку) і ваш ключ.
- **GitHub** (`raw.githubusercontent.com`): запасний пошук обкладинок у наборі libretro-thumbnails. Надсилається назва гри у вигляді назви файлу.

Ці сервіси мають власні політики конфіденційності. Memory Card не передає їм нічого, крім переліченого.

## Видалення даних

- Видалити окреме збереження: відкрийте його в бібліотеці → «Видалити…» (з пристрою, з хмари або скрізь). Видалене з хмари назавжди прибирається з Drive через 30 днів (під час першої синхронізації після цього строку).
- Видалити все з Drive: Google Drive → Налаштування → «Керування застосунками» → Memory Card → «Видалити приховані дані застосунку».
- Видалити все з пристрою: видаліть застосунок. Файли самих емуляторів при цьому лишаються на місці.

## Діти

Застосунок не призначений спеціально для дітей і не збирає персональних даних поза описаним вище.

## Зміни й контакти

Зміни цієї політики публікуються в цьому файлі разом з історією змін. Питання — через [GitHub Issues](https://github.com/jenchenUA/Memory-Card/issues).

---

# Memory Card Privacy Policy

_Effective 28 November 2026._

Memory Card syncs your emulator saves between your devices through **your own** Google Drive. The app has no servers of its own, no ads, no analytics and no crash reporting.

## What is processed and where

- **Save files you selected** in the folder wizard, plus their game title, emulator, path inside the save folder, size and content hash: stored in your Google Drive, in the app's hidden folder (`appDataFolder`), to sync them between your devices.
- **Device model and a random installation id** (e.g. "AYN Odin3 · 1a2b3c4d"): stored with each save version in the same folder, so the conflict dialog can show which device a version came from.
- **Backups** taken before a file is replaced or deleted, your folder list, library and settings, and your SteamGridDB API key if you entered one: on the device only, in the app's private storage.

## Google Drive access

The app requests only the `drive.appdata` scope, which covers **only** the app's own hidden folder. It cannot see or change any other file in your Drive. Revoke access in the app (⋮ → disconnect Google Drive) or in your Google Account settings.

## Third-party requests

- **Google** (`googleapis.com`): sign-in and Drive, as above.
- **SteamGridDB** (`steamgriddb.com`): only if you entered your own API key; game titles and your key are sent.
- **GitHub** (`raw.githubusercontent.com`): fallback cover lookup in libretro-thumbnails; the game title is sent as a file name.

## Deleting your data

- One save: open it in the library → "Delete…" (from this device, from the cloud, or everywhere). Saves deleted from the cloud are removed from Drive for good after 30 days (at the first sync after that).
- Everything in Drive: Google Drive → Settings → Manage apps → Memory Card → Delete hidden app data.
- Everything on the device: uninstall the app. The emulators' own files stay where they are.

## Changes and contact

Changes are published in this file with its history. Questions: [GitHub Issues](https://github.com/jenchenUA/Memory-Card/issues).
