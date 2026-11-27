# Промт: Етап 1 — Фундамент проєкту + spike доступу до файлів

> Скопіюй усе нижче лінії в нову сесію Claude Code, відкриту в корені репозиторію `GameSaveShelf`.

---

## Контекст

Ти працюєш над Android-додатком **SaveShelf** (репозиторій `GameSaveShelf`). Додаток знаходить встановлені емулятори, їхні збереження, синхронізує їх через Google Drive і показує як «полицю з картриджами». Повний техдизайн — у Claude Docs (артефакт «SaveShelf — технічний дизайн…»), план етапів — у `docs/roadmap.md`. Посилання на розділи дизайну позначені §.

Зараз репозиторій — **порожній шаблон Android Studio**: один модуль `:app`, AGP 9.5.3, Gradle 9.6, `minSdk 29`, `compileSdk/targetSdk 37`, Java 11, є лише AppCompat/Material, **немає ні Activity, ні Compose, ні Kotlin-коду**. Пакет `com.example.gamesaveshelf`.

Головний ризик проєкту (§2.1) — **доступ до файлів емуляторів під Scoped Storage**. Мета етапу 1 — закласти архітектурний фундамент і **одночасно** отримати робочий інструмент, яким на реальних пристроях можна виміряти, де лежать збереження та чи до них можна дістатися. Синхронізації, хмари, Room-сутностей збережень і полиць у цьому етапі **немає**.

## Мета етапу

1. Багатомодульний проєкт за §3 з Compose, Hilt, Coroutines/Flow, kotlinx.serialization, DataStore.
2. Каталог профілів емуляторів (JSON в assets, §4.3) + його парсер.
3. Виявлення встановлених емуляторів через `<queries>` + `PackageManager` (§4.1).
4. Абстракція `FileAccess` з реалізаціями **SAF** і **All files access (`MANAGE_EXTERNAL_STORAGE`)**; Shizuku — лише заглушка-інтерфейс.
5. Діагностичний екран (Spike): для кожного знайденого емулятора — кандидати шляхів, спроба доступу кожним способом, кількість знайдених файлів збережень.
6. Експорт звіту-матриці «емулятор × версія Android × спосіб доступу × результат» (Markdown + JSON) через share-intent.

## Рамки

**Входить:** усе зі списку вище, unit-тести, базова тема Compose, README розділ «Як запустити spike».

**НЕ входить (не робити):** Google Drive / авторизація, `SyncEngine`, Room-сутності `Game/SaveUnit/SaveVersion`, ZIP-упаковка, UI полиць, арт, WorkManager, реальна інтеграція Shizuku (тільки інтерфейс + стан «недоступно»), видалення файлів. **Жодного запису чи видалення в теках емуляторів** — етап 1 лише читає.

## Технічні вимоги

### 1. Gradle і модулі

- Version catalog `gradle/libs.versions.toml`: додати Kotlin (використати вбудовану підтримку Kotlin в AGP 9, якщо вона є; інакше `org.jetbrains.kotlin.android`), Compose BOM + Material 3, Compose compiler plugin, Hilt + KSP, kotlinx.serialization, kotlinx.coroutines, DataStore Preferences, Activity Compose, Lifecycle ViewModel Compose, Navigation Compose, Turbine, kotlinx-coroutines-test, JUnit. Бери актуальні стабільні версії, сумісні з AGP 9.5 / Gradle 9.6 — **перевір сумісність**, не вигадуй версії.
- Java/Kotlin target: 17 (оновити з 11).
- Convention plugins у `build-logic/` (included build): `saveshelf.android.application`, `saveshelf.android.library`, `saveshelf.android.compose`, `saveshelf.android.hilt`, `saveshelf.jvm.library`. Модулі не дублюють конфігурацію.
- Модулі цього етапу:
  - `:app` — Application (`@HiltAndroidApp`), `MainActivity` (single-activity, Compose), навігація, тема.
  - `:core:model` — **чистий Kotlin/JVM**, без Android: моделі домену.
  - `:core:files` — інтерфейс `FileAccess` + реалізації (Android library).
  - `:data:emulators` — каталог профілів, детектор емуляторів, сканер кандидатів (Android library).
  - `:feature:spike` — діагностичний екран + експорт звіту.
  - Решту модулів з §3 (`core:database`, `data:cloud`, `data:art`, `feature:library`, `feature:sync`, `feature:settings`) **не створювати** — додамо в своїх етапах.
- Пакети: `com.example.gamesaveshelf.<module>` (namespace залишаємо поточний; перейменування applicationId — не в цьому етапі).

### 2. `:core:model`

```kotlin
enum class ConsoleId { NES, SNES, GENESIS, GB, GBC, GBA, N64, PS1, PS2, PSP, GAMECUBE, WII, NDS, N3DS, SWITCH, DREAMCAST, UNKNOWN }
enum class SaveKind { BATTERY, STATE, MEMORY_CARD, FOLDER }
enum class StorageRoot { SHARED_STORAGE, APP_SPECIFIC_EXTERNAL }   // /sdcard/... vs /sdcard/Android/data/<pkg>/...
enum class AccessRequirement { NONE, SAF, ALL_FILES, SHIZUKU, ROOT }
enum class VerificationStatus { VERIFIED, UNVERIFIED }

data class SaveCandidate(
    val path: String,                 // відносно root, напр. "PSP/SAVEDATA"
    val root: StorageRoot,
    val kind: SaveKind,               // FOLDER для PPSSPP тощо
    val extensions: List<String>,     // очікувані розширення: srm, sav, mcd, state...
    val needs: AccessRequirement,
    val verification: VerificationStatus,
)

data class GameIdStrategy(val strategy: String, val pattern: String?)   // folderNamePrefix | fileNameStem | serialInFile ...

data class EmulatorProfile(
    val id: String,
    val displayName: String,
    val packages: List<String>,
    val console: List<ConsoleId>,     // RetroArch = багато консолей
    val saveCandidates: List<SaveCandidate>,
    val configFiles: List<ConfigHint>, // напр. retroarch.cfg -> savefile_directory, savestate_directory
    val gameId: GameIdStrategy,
)

data class InstalledEmulator(val profile: EmulatorProfile, val packageName: String, val versionName: String?, val versionCode: Long)
```

Моделі `@Serializable`. Без залежностей від Android.

### 3. Каталог профілів (`:data:emulators`)

- Файл `src/main/assets/emulator_profiles.json`, версія схеми в корені (`"schemaVersion": 1`, `"profiles": [...]`).
- Мінімум профілів: **RetroArch** (`com.retroarch`, `com.retroarch.aarch64`, `com.retroarch.ra32`), **PPSSPP** (`org.ppsspp.ppsspp`, `org.ppsspp.ppssppgold`), **DuckStation** (`com.github.stenzek.duckstation`), **Dolphin** (`org.dolphinemu.dolphinemu`), **AetherSX2/NetherSX2** (як приклад PS2), **Citra-форк/Lime3DS**, **melonDS**. Для кожного — кілька `saveCandidates` (shared storage і `Android/data/<pkg>/files/...`). Шляхи, які ти не можеш підтвердити, позначай `"verification": "unverified"` — **це очікувано**, spike якраз і має їх перевірити. Не вигадуй впевненості там, де її немає.
- `EmulatorCatalog` — читає й парсить JSON (kotlinx.serialization, `ignoreUnknownKeys = true`), валідує (унікальні id, непорожні packages), кидає зрозумілу помилку на битому JSON. Інтерфейс, щоб пізніше додати віддалене оновлення (§4.3, Фаза 3).
- **`<queries>` в маніфесті генерується з каталогу**, а не підтримується руками: Gradle-таска в `:data:emulators` (або в `:app`), яка читає JSON і генерує фрагмент маніфесту / manifest placeholder, підключений до merge. Якщо генерація виходить надто складною для AGP 9 — допустимо ручний список + **unit-тест, який падає, якщо пакет є в JSON, але відсутній у `<queries>`**. Не використовувати `QUERY_ALL_PACKAGES`.
- `EmulatorDetector` — `PackageManager.getPackageInfo(pkg, 0)` для кожного пакета з каталогу → `Flow<List<InstalledEmulator>>`; оновлюється на `ACTION_PACKAGE_ADDED/REMOVED` (динамічний receiver поки екран активний) і по `refresh()`.
- `ConfigReader` для RetroArch: якщо `retroarch.cfg` доступний через `FileAccess`, читає `savefile_directory`, `savestate_directory` (обробити `default`, `~`, `:/` RetroArch-плейсхолдери, лапки). Чистий парсер — у JVM-коді з тестами.

### 4. `FileAccess` (`:core:files`)

```kotlin
interface FileAccess {
    val method: AccessMethod                       // SAF, ALL_FILES, SHIZUKU
    suspend fun availability(): Availability       // AVAILABLE / NEEDS_PERMISSION / UNSUPPORTED(reason)
    suspend fun resolve(root: StorageRoot, relativePath: String): FileRef?
    suspend fun list(dir: FileRef): List<FileEntry>            // name, isDir, size, lastModified, ref
    suspend fun walk(dir: FileRef, maxDepth: Int, filter: (FileEntry) -> Boolean): Flow<FileEntry>
    suspend fun openRead(file: FileRef): InputStream
}
```

- `FileRef` — sealed: `PathRef(java.io.File)` / `DocumentRef(Uri)`. Решта коду не знає, який.
- **`SafFileAccess`**: зберігає видані tree-URI (`takePersistableUriPermission`) у DataStore; `resolve()` шукає серед виданих дерев таке, що покриває шлях; `buildIntentFor(candidate)` повертає `ACTION_OPEN_DOCUMENT_TREE` з `EXTRA_INITIAL_URI`, який відкриває picker одразу у потрібній теці (формат `content://com.android.externalstorage.documents/document/primary%3A<path>`). Обхід дерева — через `DocumentsContract.buildChildDocumentsUriUsingTree` + одним `query` на теку (не через повільний `DocumentFile.listFiles()` на кожен файл). Враховувати, що на Android 11+ корінь `Android/data` у picker недоступний — повертати `UNSUPPORTED` з поясненням для `APP_SPECIFIC_EXTERNAL`.
- **`AllFilesAccess`**: `Environment.isExternalStorageManager()`; інтент `ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION`; на API 29 — `READ_EXTERNAL_STORAGE` + `requestLegacyExternalStorage`. Дозвіл `MANAGE_EXTERNAL_STORAGE` оголосити в маніфесті **лише у build flavor `sideload`** (див. нижче), щоб flavor `play` його не мав.
- **`ShizukuFileAccess`**: тільки клас-заглушка, що повертає `UNSUPPORTED("Phase 3")`. Залежність Shizuku не додавати.
- Build flavors у `:app`: `play` і `sideload` (dimension `distribution`). У `play` доступний лише SAF.
- Читання завжди з таймаутом і на `Dispatchers.IO`; жодних записів.

### 5. Сканер кандидатів (`:data:emulators`)

`SaveCandidateProbe` для пари (`InstalledEmulator`, `SaveCandidate`) і кожного доступного `FileAccess` повертає:

```kotlin
data class ProbeResult(
    val emulatorId: String, val candidate: SaveCandidate, val method: AccessMethod,
    val outcome: ProbeOutcome,          // OK, NOT_FOUND, PERMISSION_DENIED, UNSUPPORTED, ERROR
    val filesMatched: Int, val totalBytes: Long,
    val sampleNames: List<String>,      // до 5 назв
    val durationMs: Long, val error: String?,
)
```

Валідація за §4.4 п.5: рахуємо файли з очікуваними розширеннями (для `FOLDER` — теки, що відповідають `gameId.pattern`). Обмежити глибину й кількість файлів (напр. 5 рівнів / 10 000 записів), щоб не повиснути на великих теках.

Додатково — режим «довільна тека» (§4.4 п.6): користувач вибирає теку через SAF, сканер шукає відомі розширення збережень і показує, які знайшов. Це fallback, не основний шлях.

### 6. Діагностичний екран (`:feature:spike`)

Compose, Material 3, ViewModel + `StateFlow<SpikeUiState>`, Hilt.

- Шапка: модель пристрою, версія Android / API, flavor, стан кожного `FileAccess` (кнопки «Надати SAF-доступ», «Надати доступ до всіх файлів» де застосовно).
- Список встановлених емуляторів (і окремо — згорнутий список «з каталогу, не встановлені»).
- Для кожного емулятора — картка з кандидатами шляхів: шлях, `verified/unverified`, і для кожного методу доступу — чип-результат (✓ N файлів / ✗ причина / ⏳). Кнопка «Надати доступ до цієї теки» відкриває SAF picker з `EXTRA_INITIAL_URI` саме на цьому шляху.
- Якщо для RetroArch прочитано `retroarch.cfg` — показати знайдені реальні шляхи і пробувати їх так само.
- Кнопка «Сканувати довільну теку».
- Кнопка **«Експортувати звіт»**: генерує `spike-report-<device>-<api>-<date>.md` і `.json` у `cacheDir`, ділиться через `FileProvider` + `ACTION_SEND`. Markdown — таблиця `| Емулятор | Версія | Шлях | Root | Метод | Результат | Файлів | Розмір |` + шапка з пристроєм. JSON — та сама інформація машиночитано (щоб потім злити звіти з кількох пристроїв у матрицю §14).
- Стани завантаження/помилок, темна тема, `contentDescription` для іконок. Рядки — у `strings.xml` (українська як основна мова, англійська — `values-en` можна пізніше).

### 7. Тести

- `:core:model` / JVM: серіалізація моделей туди-назад.
- `:data:emulators`: парсинг реального `emulator_profiles.json` з assets (тест падає, якщо JSON зламали), валідація дублікатів, `ConfigReader` для `retroarch.cfg` (кілька реальних форматів рядків), перевірка `<queries>` ↔ каталог, `SaveCandidateProbe` на `FakeFileAccess` (OK / NOT_FOUND / ліміти глибини).
- `:feature:spike`: ViewModel з фейковими детектором і probe (Turbine), генератор Markdown/JSON-звіту — snapshot-подібний тест на стабільний вивід.
- `FakeFileAccess` покласти в окремий test-fixtures (`:core:files` `testFixtures` або модуль `:core:testing`) — він знадобиться в етапі 3 для `SyncEngine`.
- Інструментальний тест (мінімальний): `SafFileAccess` на емуляторі з тимчасово створеним деревом через `ExternalStorageProvider` — якщо налаштування надто важке, задокументуй ручну перевірку замість нього.

## Критерії готовності (Definition of Done)

- [ ] `./gradlew assemblePlayDebug assembleSideloadDebug` проходять; `./gradlew test` зелений; `./gradlew lint` без нових error.
- [ ] APK запускається на Android 10 і на 14/15 (емулятор AVD достатньо для перевірки UI).
- [ ] На пристрої з установленим хоча б одним емулятором з каталогу: він з'являється в списку, SAF picker відкривається одразу в теці кандидата, після надання доступу показується «✓ N файлів».
- [ ] У flavor `play` немає `MANAGE_EXTERNAL_STORAGE` у змерженому маніфесті (перевірити `processPlayDebugManifest` output); у `sideload` — є і працює.
- [ ] Звіт експортується і відкривається в стороннім застосунку (Telegram/Drive/файли).
- [ ] Жоден код етапу не пише й не видаляє файли поза власними `cacheDir`/`filesDir`.
- [ ] `README.md`: як зібрати кожен flavor, як пройти spike на пристрої, куди скинути звіти.
- [ ] Коміти невеликі й логічні (Gradle/модулі → модель → каталог → FileAccess → probe → UI → звіт → тести).

## Як працювати

1. Спочатку прочитай `docs/roadmap.md` і поточні Gradle-файли; склади короткий план і покажи його перед великими змінами в Gradle.
2. Після налаштування Gradle і модулів — переконайся, що порожній проєкт збирається, перш ніж писати фічі.
3. Якщо якась версія бібліотеки / API AGP 9 поводиться не так, як очікуєш, — перевір документацію, не вгадуй; коротко зафіксуй рішення в `docs/decisions.md` (ADR-стиль: контекст → рішення → наслідки).
4. Шляхи збережень емуляторів, у яких не впевнений, — `unverified` і TODO в JSON, а не вигадані факти.
5. Наприкінці — короткий звіт: що зроблено, що не вдалося, що треба перевірити на реальних пристроях, і які відповіді на відкриті питання §15 (емулятори MVP, Android-версії, дистрибуція) потрібні від мене до етапу 2.
