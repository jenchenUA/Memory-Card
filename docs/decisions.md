# Архітектурні рішення (ADR)

## ADR-001. Багатомодульність і convention plugins (етап 1)
**Контекст.** Дизайн §3 описує ~10 модулів; у шаблоні був лише `:app`.
**Рішення.** `build-logic/` (included build) з плагінами `saveshelf.android.application|library|compose|hilt`, `saveshelf.jvm.library`. На етапі 1 створено лише `:app`, `:core:model`, `:core:files`, `:core:testing`, `:data:emulators`, `:feature:spike`; решта модулів з'являться у своїх етапах.
**Наслідки.** Нові модулі — 5–10 рядків `build.gradle.kts`. Root-проєкт перейменовано на `GameSaveShelf` (type-safe project accessors не працюють з пробілами в імені).

## ADR-002. Kotlin через вбудовану підтримку AGP 9
**Рішення.** Android-модулі не застосовують `org.jetbrains.kotlin.android` — AGP 9 компілює Kotlin сам. KGP 2.4.21 оголошено в корені (`apply false`), що піднімає версію вбудованого компілятора; `:core:model` — чистий `kotlin.jvm`. Java/Kotlin target — 17.

## ADR-003. Compose BOM 2026.09.00 замість 2026.11.01
**Контекст.** Compose 1.13 (BOM 2026.11.01) вимагає compileSdk 37.1, а локально встановлено лише платформу android-37.0.
**Рішення.** BOM 2026.09.00 (Compose 1.12.1).
**Наслідки.** Після встановлення SDK Platform 37.1+ у SDK Manager можна підняти BOM і `ProjectConfig.COMPILE_SDK`.

## ADR-004. `FileRef` — непрозорий рядок, а не `Uri`/`File`
**Рішення.** `FileRef(method, id: String)`: шлях для All files, document-URI для SAF. Решта коду не знає, що всередині.
**Наслідки.** Логіку (probe, сканер, а далі SyncEngine) можна тестувати звичайними JVM-тестами на `FakeFileAccess` без Robolectric.

## ADR-005. SAF-гранти не дублюємо в DataStore
**Контекст.** Промт пропонував зберігати tree-URI в DataStore.
**Рішення.** Джерело правди — `ContentResolver.persistedUriPermissions`: система сама зберігає й відкликає гранти, власна копія могла б розійтися з реальністю. DataStore поки не підключено.

## ADR-006. `<queries>` ведеться вручну + тест
**Рішення.** Список пакетів у `data/emulators/src/main/AndroidManifest.xml` пишеться руками; `QueriesMatchCatalogTest` падає, якщо він розходиться з `emulator_profiles.json`. Генерація маніфесту Gradle-таскою для 13 пакетів не варта складності.

## ADR-007. Flavors `play` / `sideload`
**Рішення.** `MANAGE_EXTERNAL_STORAGE` (і `READ_EXTERNAL_STORAGE` + legacy storage для Android 10) оголошено лише в `src/sideload/AndroidManifest.xml`. `AllFilesAccess` під час виконання перевіряє, чи дозвіл оголошено, і в `play` повертає `Unsupported`. У `sideload` — суфікс `.sideload` в applicationId, тож обидві збірки можна поставити поруч.

## ADR-008. Spike вимірює, а не вгадує
**Рішення.** `AllFilesAccess` свідомо пробує й `Android/data/...`; шляхи в каталозі за замовчуванням `unverified`. Звіт фіксує фактичний результат кожного методу для кожного шляху.
