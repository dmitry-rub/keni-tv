# KENI TV

Нативный лаунчер для Android TV, оптимизированный под слабые устройства
(Realtek RTD2880, ARMv7, Android 11, 2 ГБ RAM).

## Идея

- никакого интернета, аналитики и фоновых сервисов;
- крупные плитки приложений, часы, дата;
- категории: Все, Видео, ТВ, Игры, Настройки;
- HDMI/входы и системные настройки в один клик;
- светлая и тёмная темы;
- минимум зависимостей: только Kotlin stdlib, без AndroidX.

## Сборка

Локально нужен Android SDK и Gradle 8.7 / JDK 17:

```bash
gradle :app:assembleDebug
```

Или через GitHub Actions: workflow `.github/workflows/build.yml` собирает
`app-debug.apk` и кладёт его в артефакты.

## Установка

```bash
adb install -r app-debug.apk
adb shell cmd package set-home-activity tv.keni.launcher/.MainActivity
```

Штатный лаунчер остаётся установленным. Откат:

```bash
adb shell cmd package set-home-activity com.google.android.apps.tv.launcherx/.home.HomeActivity
```

## Совместимость

- minSdk 28 (Android 9), targetSdk 34;
- ARMv7/ARM64: нет нативных библиотек, подходит любой ABI;
- проверено на TCL G03_4K_GB (Android 11, RTD2880).

## Лицензия

MIT.
