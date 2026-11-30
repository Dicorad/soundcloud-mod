# SoundCloud DicoradMod

Мод декомпилированного Android-клиента SoundCloud. Репозиторий содержит только авторские правки в виде patch-файлов и читаемые Java-эквиваленты кастомных классов. Оригинальные APK, распакованные исходники SoundCloud, keystore и собранные APK в git не хранятся.

База: apktool 3.0.3, smali/resources, minSdk 26, targetSdk 35, versionName `2026.11.05-release`.

## Что реально есть в коде

- **Анти-реклама и минимализм.** Хуки в `PromotedPlayerAdsController`, `PromotedQueueStartAdsController` и навигационных целях `GoNavigationTarget`, `GoPlusNavigationTarget`, `ProUnlimitedNavigationTarget` убирают рекламные/upsell-элементы. В layout-файлах скрыты баннеры Go/GoPlus/Pro.
- **Экспорт текущего трека.** Кнопка `SAVE` в плеере открывает диалог `EXPORT TRACK` с действиями `TELEGRAM` и `DOWNLOADS`. Логика в `com.dicorad.export`: `TrackTracker` перехватывает активный трек, `TelegramExporter` получает MP3/HLS, чинит заголовок длительности MP3 и передаёт файл через `FileProvider` (`com.soundcloud.android.fileprovider`) или сохраняет в `MediaStore.Downloads/SoundCloud_Mod`. Ошибки пишутся в logcat, показываются Toast и копируются в буфер.
- **Настройки плеера.** `ModSettingsDialog` + `ModPrefs`: скорость воспроизведения, таймер сна на 15/30/60 минут и выключение, CRT/Blood-оверлеи, индикатор битрейта, таймстемп и изменённые цвета waveform.
- **Минорные UI-правки.** Пункт `MOD` в навигации, кастомный splash, бейдж битрейта, ссылка на Telegram-канал в banner-layout.

## Состав репозитория

- `patches/mod.patch` — unified diff (`-U0`) от чистой декомпиляции `base_merged.apk` к рабочему дереву (`sc_ui_src`). Секреты и личные данные в нём заменены заглушками; применяется с `--unidiff-zero`.
- `assets/dicorad_splash_branding.png` — кастомный splash-ресурс (в patch не входит как бинарный файл).
- `java_src/com/dicorad/**` — читаемые Java-эквиваленты `TrackTracker`, `TelegramExporter`, `DicoradExportButton`.
- `scripts/apply_config.py` — подставляет локальные ключи и ужесточает `file_paths.xml`.
- `scripts/build.ps1` — сборка, выравнивание, подпись и установка.
- `config.example.properties` — шаблон ключей, путей и параметров подписи.

## Подготовка исходников

Нужны JDK 21, apktool 3.0.3, `zipalign`, `apksigner`, `adb` и оригинальные split APK (`base.apk`, `split_config.arm64_v8a.apk`). Если слитого APK нет:

```bat
java -jar <APKEditor.jar> m -i base.apk -o base_merged.apk
```

Декомпилируйте чистое дерево и примените патч:

```bat
java -jar <apktool.jar> d -o sc_ui_src base_merged.apk
cd sc_ui_src
git apply -p1 --unidiff-zero ..\patches\mod.patch
cd ..
copy assets\dicorad_splash_branding.png sc_ui_src\res\drawable-nodpi\
```

`--unidiff-zero` необходим, потому что патч сгенерирован без контекста (`-U0`), а файлы декомпиляции имеют смешанные CRLF/LF переводы строк.

## Настройка

```bat
copy config.example.properties config.properties
```

Заполните `config.properties`: ключи upstream-приложения, путь к Telegram-каналу, пути к инструментам, keystore, alias/пароли и серийный номер устройства. Файл `config.properties` игнорируется git.

Примените конфиг к дереву:

```bat
python scripts/apply_config.py --tree sc_ui_src --config config.properties
```

Скрипт подставляет значения в `res/values/strings.xml` и `AndroidManifest.xml`, обновляет Telegram-ссылку и удаляет `<root-path .../>` из `res/xml/file_paths.xml`.

## Сборка и установка

Через скрипт:

```bat
powershell -ExecutionPolicy Bypass -File scripts\build.ps1 -Config config.properties
```

Эквивалент вручную:

```bat
rd /s /q sc_ui_src\build
java -jar <apktool.jar> b sc_ui_src -o sc_ui_unsigned.apk
<zipalign.exe> -p -f 4 sc_ui_unsigned.apk sc_ui_aligned.apk
java -jar <apksigner.jar> sign --ks <keystore> --ks-key-alias <alias> --ks-pass pass:<storepass> --key-pass pass:<keypass> --v1-signing-enabled false --v2-signing-enabled true --v3-signing-enabled false --min-sdk-version 26 --out SoundCloud_DicoradMod.apk sc_ui_aligned.apk
adb -s <serial> install -r SoundCloud_DicoradMod.apk
```

Удалять `sc_ui_src\build` перед сборкой обязательно: иначе apktool может переиспользовать устаревший `resources.zip` и вернуть старые layout-ы (например, `GET PRO` вместо Telegram-ссылки).

Для диагностики:

```bat
adb -s <serial> logcat -c
adb -s <serial> logcat -s DicoradMod DICORAD_SAVE
```

## Безопасность

В репозитории нет захардкоженных ключей, кук, сессионных токенов, bot-токенов Telegram и приватных путей автора. Значения, найденные в декомпилированных ресурсах SoundCloud (`client_id`, `google_api_key`, `firestore_api_key`, `sentry_dsn`, `segment_write_key_new_source`, `statsig_client_id`, `datadome_client_key`, `moengage_key`, `apps_flyer_dev_key`, `obfuscated_client_secret*`, `com.snap.kit.clientId`, AdMob app ID), вынесены в `config.example.properties` как заглушки и подставляются локально. Keystore и пароли подписи также задаются только в локальном конфиге.

## Известные ограничения

- `DicoradExportButton.isPlaybackActive()` считает `PAUSED/STOPPED` активным состоянием и блокирует диалог экспорта; экспорт доступен только во время воспроизведения.
- `ModPrefs.getSleepStatusText()` инвертирует подпись активного таймера (`TIMER: OFF`).
- В `BaseExoPlayer.n()` инвертирована проверка перед `toString()`, возможен `NullPointerException`.
- В upstream-ресурсах остаются широкие `external-path` записи FileProvider; `<root-path>` удаляется скриптом конфигурации.

## Лицензия

MIT, 2026, Dicorad. Код является производной модификацией SoundCloud; исходное приложение и его ресурсы остаются собственностью соответствующих правообладателей.
