# SoundCloud DicoradMod

Мод декомпилированного Android-клиента SoundCloud. Репозиторий содержит только авторские правки: patch-файлы, скрипты, конфиг-шаблон и читаемые Java-эквиваленты кастомных классов. Оригинальные APK, распакованные исходники SoundCloud, keystore и собранные APK в git не хранятся.

- База: apktool 3.0.3, smali/resources
- minSdk: 26, targetSdk: 35
- versionName: 2026.11.05-release

## Что есть в моде

- **Антиреклама и минимализм.** Хуки в `PromotedPlayerAdsController`, `PromotedQueueStartAdsController` и навигационных целях `GoNavigationTarget`, `GoPlusNavigationTarget`, `ProUnlimitedNavigationTarget` убирают рекламные/апселл-элементы. В layout-файлах скрыты баннеры Go/GoPlus/Pro.
- **Экспорт текущего трека.** Кнопка в плеере открывает диалог `EXPORT TRACK` с действиями `TELEGRAM` и `DOWNLOADS`. Логика в `com.dicorad.export`: `TrackTracker` отслеживает активный трек, `TelegramExporter` получает MP3/HLS, исправляет заголовок длительности MP3, передаёт файл через `FileProvider` (`com.soundcloud.android.fileprovider`) или сохраняет в `MediaStore.Downloads/SoundCloud_Mod`. При старте скачивания показывается Toast `Скачивание...`.
- **Настройки плеера.** `ModSettingsDialog` + `ModPrefs`: настройки воспроизведения, таймер сна и визуальные опции (по текущему патчу).
- **Правки UI.** Пункт MOD в навигации, кастомный splash, бейдж битрейта, Telegram-ссылка `t.me/Dicorad_cpp` в banner-layout.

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

Заполните `config.properties` локальными значениями (ключи upstream, Telegram-канал, пути к инструментам, keystore, alias/pass, serial устройства). Файл `config.properties` в git не коммитится.

```bat
python scripts\apply_config.py --tree sc_ui_src --config config.properties
```

Скрипт подставляет значения в `res/values/strings.xml` и `AndroidManifest.xml`, обновляет Telegram-ссылку и удаляет `<root-path .../>` из `res/xml/file_paths.xml`.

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

MIT, 2026, Dicorad. Код является производной модификацией SoundCloud; исходное приложение и его ресурсы остаются собственностью соответствующих правообладателей.
