# Release and branch workflow

Rules for an agent working in this repository. Read them before touching git.

## 1. Text language: English first, Russian second everywhere

Every piece of text in git is bilingual, English half first:

- commit message: English subject and body, blank line, Russian subject and body;
- pull request: title `EN title / RU title`, body English then `---` then Russian;
- release notes, documentation: English version, `---`, Russian version.

Russian UI strings inside English text are fine ("the «Настройки» button"); the rule is about which half comes first.

## 2. `main` is protected — never push to it

`main` has three required status checks and `enforce_admins`; a direct `git push` is rejected with `GH006`. Every change goes through a branch and a pull request.

Never rewrite history that is already shipped and never force-push `main`, unless the user explicitly asks for a history rewrite. If that happens: take a `git bundle create --all` backup first, delete the protection with `DELETE /branches/main/protection`, force-push, then restore the protection with the same settings (strict, enforce_admins, allow_force_pushes=false, allow_deletions=false, the three check names).

## 3. Branch names

| Change | Branch | Version bump |
| --- | --- | --- |
| Shipped feature or fix (goes to a release) | `v<versionName>`, e.g. `v1.0.13` | yes, see below |
| Bug fix or feature that will ship later | `fix/…`, `feat/…` | no |
| Documentation only | `docs/…` or `chore/…` | no |
| CI or workflows only | `ci/…` | no |

A release branch is created from `main` and its name must equal the `versionName` it sets: CI fails the pull request when the branch name and `versionName` disagree, so the tag after merge cannot drift from the APK.

Merged branches are kept, not deleted: they are the history of the task and the state it started from.

## 4. Pull request

1. `git checkout -B <branch> main`, do the work, commit.
2. `git push -u origin <branch>`.
3. Open a PR against `main`: title `EN title / RU title`, body English then `---` then Russian, with a short summary and the affected areas.
4. Wait for all three checks: **Build & unit tests**, **Upgrade smoke (previous release -> current build)**, **Instrumented smoke tests (API 33)**.
5. Merge with a merge commit (`merge_method: merge`), never squash, never rebase-merge.
6. `git checkout main && git pull` and confirm `git status` is clean.

A red check is never merged. If a check fails for environmental reasons (network on the runner), fix the test so it skips honestly instead of loosening the assertion that matters.

## 5. Versioning and release

Version lives in [`app/build.gradle.kts`](app/build.gradle.kts): `versionCode` grows by 1 for every release, `versionName` is semver and matches the tag.

Release steps:

1. Branch `v<versionName>` from `main`.
2. Bump `versionCode` (+1) and `versionName`, nothing else in that commit.
3. Add `docs/releases/v<versionName>.md` (see the template below).
4. PR → green checks → merge.
5. Tag the merge commit on `main`: `git tag -a v<versionName> -m "v<versionName>" && git push origin v<versionName>`.
6. The `Release` workflow builds the signed APK, verifies the signature and publishes a GitHub Release whose title is the bare version (`1.0.13`) and whose body is `docs/releases/v<versionName>.md`.

Rolling back a bad merge is a new branch with `git revert -m 1 <merge-sha>`, a PR and the usual green CI — never a force-push. Rolling back a bad release means shipping the next patch tag from the reverted state; older tags and their APKs stay published.

## 6. Release notes template

`docs/releases/v<version>.md`, English first, then `---`, then Russian. No "checks"/"проверки" section — that is not release information.

```markdown
## What's new in X.Y.Z

<one line: what kind of release this is>

**<topic>**

- <what changed for the user, in plain words>

**Files**

| File | Size | SHA-256 |
| --- | --- | --- |
| `X-BAR-X.Y.Z.apk` | ~101 MB | `<sha256 of the asset>` |

**Build:** Kotlin, Compose, Xray-core vX, version X.Y.Z.

---

## Что нового в X.Y.Z

<одна строка: какой это релиз>

**<тема>**

- <что изменилось для пользователя, простыми словами>

**Файлы**

| Файл | Размер | SHA-256 |
| --- | --- | --- |
| `X-BAR-X.Y.Z.apk` | ~101 МБ | `<sha256>` |

**Сборка:** Kotlin, Compose, Xray-core vX, версия X.Y.Z.
```

The SHA-256 is the asset digest after the release is published; for a release prepared in advance write the table without it and fill it in after publication. The workflow fails the release when the notes file is missing or has no `## ` heading.

## 7. Local checks before pushing

- Unit tests and the debug APK: `gradlew.bat :app:testDebugUnitTest :app:assembleDebug --console=plain "-Dorg.gradle.jvmargs=-Xmx3g -XX:MaxMetaspaceSize=1g -Dfile.encoding=Cp1251"`. The `file.encoding` part is required here: this home directory is not ASCII, and without it Gradle's test worker cannot start.
- Instrumented tests run in CI on the emulator; do not burn time starting them locally unless the user asks.
- Never claim a check passed without reading its status.

## 8. What not to do

- No direct pushes to `main`, no force-pushes without an explicit instruction.
- No deleting merged branches.
- No release without `docs/releases/v<version>.md`.
- No squash merges: the merge commit and the branch are the record of the task.
- No rewriting shipped tags or release bodies of past versions, except when the user asks for a format change.

---

# Работа с релизами и ветками

Правила для агента, который работает в этом репозитории. Прочитать до любых действий с git.

## 1. Язык текста: сначала английский, потом русский

Каждый текст в git двуязычен, английская половина идёт первой:

- сообщение коммита: английские тема и тело, пустая строка, русские тема и тело;
- пул-реквест: заголовок `EN title / RU title`, тело — английское, затем `---`, затем русское;
- описание релиза, документация: английская версия, `---`, русская версия.

Русские названия интерфейса внутри английского текста допустимы («кнопка «Настройки»»); правило только про порядок половин.

## 2. `main` защищён — пушить в него нельзя

У `main` три обязательных чека и `enforce_admins`; прямой `git push` отклоняется с `GH006`. Любое изменение идёт через ветку и пул-реквест.

Не переписывать уже выпущенную историю и не делать force-push в `main`, если пользователь явно не попросил переписать историю. Если попросил: сначала `git bundle create --all` (бэкап), затем снять защиту `DELETE /branches/main/protection`, force-push, затем вернуть защиту теми же настройками (strict, enforce_admins, allow_force_pushes=false, allow_deletions=false, три имени чеков).

## 3. Имена веток

| Изменение | Ветка | Бамп версии |
| --- | --- | --- |
| Выпускаемая доработка или фикс | `v<versionName>`, например `v1.0.13` | да, см. ниже |
| Фикс или доработка «на потом» | `fix/…`, `feat/…` | нет |
| Только документация | `docs/…` или `chore/…` | нет |
| Только CI и workflow | `ci/…` | нет |

Ветка релиза создаётся от `main`, и её имя должно совпадать с `versionName`, который она выставляет: CI валит пул-реквест при расхождении, поэтому тег после мержа не разойдётся с APK.

Смерженные ветки сохраняются: это история задачи и состояние, из которого она началась.

## 4. Пул-реквест

1. `git checkout -B <branch> main`, работа, коммит.
2. `git push -u origin <branch>`.
3. Открыть PR в `main`: заголовок `EN title / RU title`, тело — английское, `---`, русское, с кратким описанием и затронутыми местами.
4. Дождаться трёх чеков: **Build & unit tests**, **Upgrade smoke (previous release -> current build)**, **Instrumented smoke tests (API 33)**.
5. Мержить merge-коммитом (`merge_method: merge`), не squash и не rebase-merge.
6. `git checkout main && git pull`, убедиться, что `git status` чистый.

Красный чек не мержится. Если чек упал по инфраструктурной причине (сеть на раннере), правится тест — он должен честно пропускаться, а не ослабляться важный assert.

## 5. Версии и релиз

Версия живёт в [`app/build.gradle.kts`](app/build.gradle.kts): `versionCode` растёт на 1 на каждый релиз, `versionName` — semver и совпадает с тегом.

Порядок:

1. Ветка `v<versionName>` от `main`.
2. В отдельном коммите поднять `versionCode` (+1) и `versionName`, больше ничего.
3. Добавить `docs/releases/v<versionName>.md` (шаблон ниже).
4. PR → зелёные чеки → merge.
5. Тег на merge-коммит в `main`: `git tag -a v<versionName> -m "v<versionName>" && git push origin v<versionName>`.
6. Workflow `Release` собирает подписанный APK, проверяет подпись и публикует GitHub Release: заголовок — голый номер версии (`1.0.13`), тело — `docs/releases/v<versionName>.md`.

Откат плохого мержа — новая ветка с `git revert -m 1 <merge-sha>`, PR и обычный зелёный CI, никогда force-push. Откат плохого релиза — следующий патч-тег из откаченного состояния; старые теги и их APK остаются опубликованными.

## 6. Шаблон описания релиза

`docs/releases/v<версия>.md`, сначала английский, затем `---`, затем русский. Раздела «проверки» нет — это не информация о релизе.

Шаблон — в английской половине этой инструкции (раздел 6); структура: `## What's new in X.Y.Z` / `## Что нового в X.Y.Z`, тематические блоки, таблица **Files** / **Файлы** с SHA-256, строка **Build** / **Сборка**.

SHA-256 — дайджест ассета после публикации; если описание готовится заранее, таблица пишется без него и заполняется после. Workflow падает, если файла нет или в нём нет заголовка `## `.

## 7. Локальные проверки перед пушем

- Юнит-тесты и debug-APK: `gradlew.bat :app:testDebugUnitTest :app:assembleDebug --console=plain "-Dorg.gradle.jvmargs=-Xmx3g -XX:MaxMetaspaceSize=1g -Dfile.encoding=Cp1251"`. Параметр `file.encoding` здесь обязателен: домашний каталог не в ASCII, без него тестовый воркер Gradle не стартует.
- Инструментальные тесты идут в CI на эмуляторе; не тратить время на локальный запуск, если пользователь не просил.
- Никогда не заявлять, что чек прошёл, не прочитав его статус.

## 8. Чего не делать

- Никаких прямых пушей в `main` и force-push без явного указания.
- Не удалять смерженные ветки.
- Не выпускать релиз без `docs/releases/v<версия>.md`.
- Не делать squash-мерж: merge-коммит и ветка — это запись задачи.
- Не переписывать выпущенные теги и тела прошлых релизов, кроме случая, когда пользователь просит сменить формат.
