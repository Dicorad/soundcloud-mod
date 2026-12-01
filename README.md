# SoundCloud DicoradMod

Мод декомпилированного Android-клиента SoundCloud. Репозиторий содержит только авторские правки: patch-файлы, скрипты, конфиг-шаблон и читаемые Java-эквиваленты кастомных классов. Оригинальные APK, распакованные исходники SoundCloud, keystore и собранные APK в git не хранятся.

- База: apktool 3.0.3, smali/resources
- minSdk: 26, targetSdk: 35
- versionName: 2026.11.05-release

## Что есть в моде

- **Антиреклама и минимализм.** Хуки в `PromotedPlayerAdsController`, `PromotedQueueStartAdsController` и навигационных целях `GoNavigationTarget`, `GoPlusNavigationTarget`, `ProUnlimitedNavigationTarget` убирают рекламные/апселл-элементы. В layout-файлах скрыты баннеры Go/GoPlus/Pro.
- **Track export.** A player button opens the `EXPORT TRACK` dialog, where you can choose how to save the current track: **TELEGRAM** or **DOWNLOADS**. The export logic lives in `com.dicorad.export`: `TrackTracker` detects the active track, and `TelegramExporter` fetches the MP3/HLS source, fixes the MP3 duration header when needed, then either shares the file through `FileProvider` (`com.soundcloud.android.fileprovider`) for Telegram/export intents, or saves it locally to the MediaStore Downloads collection (`SoundCloud_Mod`). A `Скачивание...` toast is shown when the download starts.
- **Настройки плеера.** `ModSettingsDialog` + `ModPrefs`: настройки воспроизведения, таймер сна и визуальные опции (по текущему патчу).
- **Правки UI.** Пункт MOD в навигации, кастомный splash, бейдж битрейта, правки banner/title layout-ов.

## Состав репозитория

- `patches/mod.patch` — unified diff от чистой декомпиляции `base_merged.apk` до рабочего дерева; секреты/личные данные заменены плейсхолдерами. Применять с `--unidiff-zero`.
- `assets/dicorad_splash_branding.png` — кастомный splash-ресурс.
- `java_src/com/dicorad/**` — читаемые Java-эквиваленты (`TrackTracker`, `TelegramExporter`, `DicoradExportButton`).
- `scripts/apply_config.py` — подставляет локальные значения и ужесточает `file_paths.xml`.
- `scripts/build.ps1` — сборка, zipalign, подпись, опциональная установка через adb.
- `config.example.properties` — шаблон ключей, путей и параметров подписи.

## Подготовка исходников

Нужны JDK 21, apktool 3.0.3, zipalign, apksigner, adb и оригинальные split APK (`base.apk`, `split_config.arm64_v8a.apk`).

Слияние split APK (если нужен merged APK):

```bat
java -jar <APKEditor.jar> m -i base.apk -o base_merged.apk
```

Декомпиляция и применение патча:

```bat
java -jar <apktool.jar> d -o sc_ui_src base_merged.apk
cd sc_ui_src
git apply -p1 --unidiff-zero ..\patches\mod.patch
cd ..
copy assets\dicorad_splash_branding.png sc_ui_src\res\drawable-nodpi\
```

`--unidiff-zero` обязателен: patch сгенерирован с `-U0`.

## Настройка

```bat
copy config.example.properties config.properties
```

Заполните `config.properties` локальными значениями (ключи upstream, пути к инструментам, keystore, alias/pass, serial устройства). Файл `config.properties` в git не коммитится.

```bat
python scripts\apply_config.py --tree sc_ui_src --config config.properties
```

Скрипт подставляет значения в `res/values/strings.xml` и `AndroidManifest.xml`, обновляет настроенные ссылки и удаляет `<root-path .../>` из `res/xml/file_paths.xml`.

## Сборка и установка

Через скрипт:

```bat
powershell -ExecutionPolicy Bypass -File scripts\build.ps1 -Config config.properties
```

Вручную:

```bat
rd /s /q sc_ui_src\build
java -jar <apktool.jar> b sc_ui_src -o sc_ui_unsigned.apk
<zipalign.exe> -p -f 4 sc_ui_unsigned.apk sc_ui_aligned.apk
java -jar <apksigner.jar> sign --ks <keystore> --ks-key-alias <alias> --ks-pass pass:<storepass> --key-pass pass:<keypass> --v1-signing-enabled false --v2-signing-enabled true --v3-signing-enabled false --min-sdk-version 26 --out SoundCloud_mod.apk sc_ui_aligned.apk
adb -s <serial> install -r SoundCloud_mod.apk
```

Перед сборкой обязательно удаляйте `sc_ui_src\build`, иначе apktool может переиспользовать устаревший `resources.zip`.

Диагностика:

```bat
adb -s <serial> logcat -c
adb -s <serial> logcat -s DicoradMod DICORAD_SAVE
```

## Безопасность

В репозитории нет захардкоженных личных ключей, кук, сессионных токенов, bot-токенов Telegram и приватных путей автора. Значения из декомпилированных ресурсов SoundCloud вынесены в `config.example.properties` как плейсхолдеры и подставляются локально. Keystore и пароли подписи задаются только в локальном `config.properties`.

## Лицензия

2026, MIT Dicorad. Код является производной модификацией SoundCloud; исходное приложение и его ресурсы остаются собственностью соответствующих правообладателей.
