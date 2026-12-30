[English](README.md) | [**Русский**](README.ru.md) | [简体中文](README.zh-CN.md)

# metuxa

[![Source license: MIT](https://img.shields.io/badge/Source%20license-MIT-6B7280?style=flat-square)](LICENSE)
[![Release: v0.5.3](https://img.shields.io/badge/Release-v0.5.3-18785A?style=flat-square&logo=github&logoColor=white)](https://github.com/romantrnt/metuxa/releases/tag/v0.5.3) [![Linux: AppImage](https://img.shields.io/badge/Linux-AppImage-584096?style=flat-square&logo=linux&logoColor=white)](https://github.com/romantrnt/metuxa/releases/download/v0.5.3/metuxa-0.5.3-x86_64.AppImage) [![Quest: APK](https://img.shields.io/badge/Quest-APK-2F65A8?style=flat-square&logo=meta&logoColor=white)](https://github.com/romantrnt/metuxa/releases/download/v0.5.3/metuxa-0.5.3-arm64-v8a.apk) [![Build checks](https://github.com/romantrnt/metuxa/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/romantrnt/metuxa/actions/workflows/ci.yml)

Рабочий стол Linux в изменяемых окнах Quest. Запустите трансляцию на ПК, свяжите гарнитуру и разместите поток в окне Horizon Home. Панель управления Linux и клиент Quest — нативные приложения.

<p align="center">
  <a href="docs/assets/quest-launcher.png"><img src="docs/assets/quest-launcher.png" width="900" alt="На Quest сразу видны три способа подключения"></a>
</p>

[**Скачать оба приложения**](https://github.com/romantrnt/metuxa/releases/tag/v0.5.3) · [Подключение](#whats-new) · [Полное руководство](docs/USER-GUIDE.ru.md)

<a name="install"></a>

## Установите один релиз на оба устройства

**Текущий релиз — 0.5.3.** Скачайте [AppImage x86-64](https://github.com/romantrnt/metuxa/releases/download/v0.5.3/metuxa-0.5.3-x86_64.AppImage) и [APK ARM64](https://github.com/romantrnt/metuxa/releases/download/v0.5.3/metuxa-0.5.3-arm64-v8a.apk). Сверьте файлы с [SHA256SUMS](https://github.com/romantrnt/metuxa/releases/download/v0.5.3/SHA256SUMS).

| Устройство | Перед установкой |
|---|---|
| ПК с Linux | x86-64, glibc **2.39+**, Wayland, PipeWire и совместимый портал захвата. Ubuntu 24.04 подходит; 22.04 — нет. |
| Quest | Гарнитура ARM64 с Android API **32+**. В манифесте указаны Quest 3 и Quest Pro. ADB используется для установки, а не трансляции. |

```sh
chmod +x metuxa-0.5.3-x86_64.AppImage
./metuxa-0.5.3-x86_64.AppImage
```

Первая установка при одной подключённой авторизованной гарнитуре разработчика:

```sh
adb install metuxa-0.5.3-arm64-v8a.apk
```

Откройте **metuxa 🐧** в библиотеке гарнитуры. Для уже установленного релиза следуйте [инструкции обновления](docs/UPDATES.md); не удаляйте приложение ради обхода несовпавшей подписи. [FUSE и требования AppImage](docs/APPIMAGE.md).

<a name="whats-new"></a>

## Выберите маршрут и сравните код

| Маршрут | С чего начать | Что требуется |
|---|---|---|
| **Локальная сеть** | Подключите оба устройства к одной LAN; начните с ПК. | ПК и гарнитура должны быть доступны друг другу. |
| **USB-кабель** | Начните с Quest: выберите USB, разрешите сеть и оставьте поиск открытым. | Кабель передачи данных, CDC-NCM на гарнитуре и активный NCM-интерфейс Linux. Зарядки или ADB недостаточно. |
| **Частная VPN** | Подключите оба устройства к существующей VPN; начните с ПК. | Android 13+ и работающий частный туннель. Metuxa не создаёт реле и не пробрасывает порты. |

1. На Linux выберите тот же маршрут в **Connect**, затем **Start sharing** и экран. Дождитесь **Listening**. Для новой гарнитуры на этой же странице нажмите **Pair a headset**.
2. На Quest выберите ПК в выбранном маршруте. Сравните **все десять цифр** и подтверждайте на обоих экранах только при совпадении. Цифры сравнивают, а не вводят.
3. Откройте панель. Для завершения используйте **Disconnect all** на Quest или **Stop sharing** на Linux.

![Лаунчер Quest: локальная сеть, USB и VPN](docs/assets/quest-launcher.png)

*На скриншотах — образцы устройств и адресов, тестовая сборка, а не живая сессия гарнитуры. В заголовке Quest сохранена тестовая версия.*

[Подробное подключение и связывание](docs/USER-GUIDE.ru.md#whats-new) · [Диагностика USB/VPN](docs/ROUTING.md) · [Запоминание и отзыв доступа](docs/TRUST.md)

<a name="panels-and-input"></a>

## Когда рабочий стол уже виден

До трёх панелей показывают физический экран и поддерживаемые виртуальные мониторы. Совместимый портал может передать одно окно в режиме просмотра. Поддерживаемый виртуальный монитор меняет ориентацию; физический повторяет свою реальную ориентацию.

<p><img src="docs/assets/connection-usb.png" width="48%" alt="Страница Connect на Linux, выбран USB"> <img src="docs/assets/quest-usb.png" width="48%" alt="Поиск USB на Quest с найденным ПК"></p>

**По умолчанию — только просмотр.** Движение, нажатия, прокрутка и клавиатура имеют раздельные разрешения. Необязательный системный звук воспроизводится на основной панели; микрофон не передаётся. Собственный ввод ПК и элементы управления приложения доступны и при блокировке передаваемого указателя.

[Ориентация панелей](docs/ORIENTATION.md) · [Модель ввода и ограничения](client/quest/README.md) · [Настройки и обновления](docs/USER-GUIDE.ru.md#настройки-и-обновления)

<a name="connection-model"></a>

## Что проходит по соединению

```text
Захват Wayland → кодирование H.265 / H.264 → шифрованные медиаданные → декодер Quest → панель
             Панель Linux ↔ управляющий канал pinned TLS ↔ лаунчер Quest
```

Управляющий канал аутентифицирует другую сторону; незашифрованного резервного медиаканала нет. Обнаружение устройства не доказывает его подлинность. Не публикуйте коды и не пробрасывайте порты в интернет. Обнаружение по умолчанию — UDP 7877, управление TLS — TCP 7878–7880, UDP-порты медиаданных согласуются отдельно.

Получатель отличает перестановку пакетов от потери и запрашивает восстановление. **Измеренных заявлений о задержке в гарнитуре здесь нет.** Используйте [методику по этапам](docs/LATENCY.md) или снимайте экран и линзу вместе.

PC VR — отдельный путь: остановите трансляцию рабочего стола, затем через [PC VR companions](docs/PCVR.md) откройте отдельно установленную панель ALVR или WiVRn. Панели Metuxa двумерные; это не драйвер SteamVR и не среда OpenXR.

<a name="build-from-source"></a>

## Сборка, проверка и разработка

[Инструкция сборки](docs/BUILD.md) описывает C++20, Meson/Ninja, GTK4/gtkmm, sdbus-c++ **1.5**, PipeWire и инструменты Android. Панели управления нужен `metuxa-server` рядом с ней или в `PATH`. Команды и карта проекта сохранены в [полном руководстве](docs/USER-GUIDE.ru.md#сборка-из-исходников).

Для проверки есть [изолированные GTK-тесты](client/gtk/README.md#build-and-tests), [ручной список сценариев](docs/MANUAL-TESTS.md) и [правила участия](CONTRIBUTING.md). `--help` и `--validate` проверяют параметры без запуска захвата, сети и ввода.

0.5.3 исправляет расписание декодера Quest при пачках пакетов и цикл завершения PipeWire. [Описание релиза](https://github.com/romantrnt/metuxa/releases/tag/v0.5.3) · [Точный исходный код релиза](https://github.com/romantrnt/metuxa/commit/5d32bf226831056b757b350ace1657d3e5897082).

<a name="credits-and-license"></a>

## Происхождение, безопасность и распространение

Metuxa продолжает [MetaShare](https://github.com/makemake-kbo/metashare), сохраняя историю и атрибуцию MIT. [Лицензия MIT исходников](LICENSE) не заменяет условия включённых зависимостей; дистрибутив с GPL-вариантами FFmpeg/x264 имеет дополнительные обязательства. [Уведомления о стороннем коде](THIRD-PARTY-NOTICES.md).

[Модель безопасности](docs/SECURITY.md) · [Сообщение об уязвимости](SECURITY.md) · [Полное руководство](docs/USER-GUIDE.ru.md)

Независимый проект, не связанный с Meta и не одобренный ею. Марки Meta и Quest принадлежат их владельцам.

<details>
<summary>Полное оглавление руководства</summary>

<a name="подключение-в-053"></a>
[Подключение в 0.5.3](docs/USER-GUIDE.ru.md#подключение-в-053)

<a name="установка-053"></a>
[Установка 0.5.3](docs/USER-GUIDE.ru.md#установка-053)

<a name="рабочий-стол-остаётся-вашим"></a>
[Рабочий стол остаётся вашим](docs/USER-GUIDE.ru.md#рабочий-стол-остаётся-вашим)

<a name="настройки-и-обновления"></a>
[Настройки и обновления](docs/USER-GUIDE.ru.md#настройки-и-обновления)

<a name="предсказуемый-ввод"></a>
[Предсказуемый ввод](docs/USER-GUIDE.ru.md#предсказуемый-ввод)

<a name="сборка-из-исходников"></a>
[Сборка из исходников](docs/USER-GUIDE.ru.md#сборка-из-исходников)

<a name="безопасность-и-совместимость"></a>
[Безопасность и совместимость](docs/USER-GUIDE.ru.md#безопасность-и-совместимость)

<a name="структура-проекта"></a>
[Структура проекта](docs/USER-GUIDE.ru.md#структура-проекта)

<a name="благодарности-и-лицензия"></a>
[Благодарности и лицензия](docs/USER-GUIDE.ru.md#благодарности-и-лицензия)

</details>
