# Lenovo Legion Y700 2025 · crDroid 12.14 R14.1

**TB321FU / kirby** · Android 16 · R14.1_20261230 · Unofficial

[简体中文](#zh) · [English](#en) · [Русский](#ru)　|　[CHANGELOG.md](CHANGELOG.md)

<a id="zh"></a>
## 简体中文 · 安装说明

**只适用于 TB321FU。本项目以 PCR_184 固件为基础。请先备份内部存储、应用数据和验证器等重要资料。9008 脚本会写入 userdata 和 metadata，请按清空全部数据处理。**

先确认机型、固件和引导状态。其他代次、其他固件或不确定设备是否兼容时请停止。不要为安装本包盲目降级、解锁或重新上锁。非官方镜像使用 AOSP 测试密钥，不具备厂商官方签名的信任保证。

### 选择文件

- 文件名包含 rec 和 no_ksu 的 ZIP 为无内置 Root 版。包含 rec 和 sukisu 的 ZIP 内置 SukiSU Nova，具有更高权限和应用兼容风险。
- 9008_fastboot 是 Windows 二合一线刷包，内含两个版本。只选一种刷写方式和一个版本。该 ZIP 不能用作 Recovery 更新包。
- recovery.img 是独立恢复镜像。已使用兼容 Recovery 的用户无需单独刷写。源码和技能压缩包供开发者使用。

下载后对照 SHA256SUMS.txt。Windows 可在 PowerShell 中运行 `Get-FileHash -Algorithm SHA256 -LiteralPath '.\下载的文件名'`，将示例路径换成实际文件。哈希不匹配时停止。校验和应从可信发布渠道获取。

### 同系列系统升级

1. 设备已在兼容的 kirby 系统和 Recovery 上时，优先使用完整卡刷包。保持供电稳定，电脑准备好 Android SDK Platform-Tools。
2. 进入 Recovery。使用音量键移动、电源键确认，选择 Apply update。若出现子菜单，选择 Apply from ADB。Recovery 界面支持跟随系统语言显示中文、英文与俄语。
3. 用可靠的数据线连接电脑（在 Recovery 下默认请使用平板**长边 USB-C 接口**），运行 `adb devices`，确认目标设备显示 sideload。运行 `adb sideload "实际卡刷包文件名.zip"`，无需解压。
4. 以平板上的安装结果为准。出现签名、设备型号、版本或分区校验错误时停止，并保留报错信息。成功后选择重启系统，等待首次启动完成。不要在重启前另外修改新槽位的启动镜像。
5. 首次从其他系统迁移不保证能保留数据。若当前系统、Recovery 或底包不匹配，先确认适用的迁移方案。

### Windows 线刷

完整解压至新的短英文路径，建议在 NTFS 卷预留 30 GB 可用空间。不要混入旧版本镜像或复用已合并的 super.img。

- **Fastboot** 仅适用于允许写入所需分区的设备。先用 `fastboot devices` 确认连接，再运行 flash_fastboot.bat 并按菜单选择版本。脚本合并 super、写入启动与系统分区并激活 A 槽。它不会替你建立 PCR_184 固件环境。失败时不要继续切槽或强制重启。
- **9008** 用于具备对应驱动、兼容底包和恢复条件的维护场景。此路径会改写分区表、底层固件、写入空 `metadata` 并擦除 `userdata`（首次开机自动按真实闪存全容量格式化，全部用户数据将被清空）。确认已备份、机型匹配且只有目标设备连接后，再运行 `flash_9008.bat`（支持中/英/俄三语菜单），选择语言与版本并核对设备管理器中的 9008 COM 端口。握手或写入失败时保留完整输出，停止重试。
- 脚本启动时先选择语言（`[1] 简体中文 / [2] English / [3] Русский`，回车默认系统语言），再选版本（`1` 无 Root，`2` SukiSU）。写入期间不要断开数据线。不要单独替换另一版本的 init_boot 或 vbmeta。

本次校验采用离线检查，未在每种设备状态下执行实际刷写。遇到问题请注明机型、原版本、安装方式、报错步骤和使用的 USB 接口，分享日志前请遮盖设备标识和个人信息。

<a id="en"></a>
## English · Installation

**TB321FU only. This release is based on PCR_184 firmware. Back up internal storage, app data and authenticator recovery codes before you start. The 9008 script writes to `userdata` and `metadata`. Expect all user data to be erased.**

Check the tablet model, base firmware and bootloader state. Stop if you have another generation, a different firmware base or any doubt about compatibility. Do not downgrade, unlock or relock the bootloader just to install this release. These unofficial images use AOSP test keys and do not carry Lenovo’s production signature.

### Choose a file

- The `rec` ZIP with `no_ksu` has no built-in root. The `rec` ZIP with `sukisu` includes SukiSU Nova. Root grants elevated privileges and can affect app compatibility.
- The Windows `9008_fastboot` archive contains both variants. Choose one method and one variant. Do not sideload this archive in Recovery.
- `recovery.img` is a standalone recovery image. Skip it if you already have a compatible recovery. The source bundle and AI skill ZIP are for developers.

Compare your download with `SHA256SUMS.txt` from a trusted release channel. In PowerShell, run `Get-FileHash -Algorithm SHA256 -LiteralPath '.\filename.zip'` with the actual filename. Stop if the hashes differ.

### Update from a compatible kirby build

1. Use the full `rec` ZIP if you already run a compatible kirby build and recovery. Charge the tablet and install Android SDK Platform-Tools on the computer.
2. Boot into Recovery. Use the volume buttons to navigate and the power button to confirm. Select **Apply update**, then **Apply from ADB** if a submenu appears. Recovery follows the system language (Chinese, English and Russian).
3. Connect a reliable USB data cable (in Recovery, use the **long-edge USB-C port** for ADB/sideload). Run `adb devices` and confirm that the target device is in `sideload` mode. Run `adb sideload "filename.zip"` using the name of your chosen `rec` ZIP. Leave the ZIP compressed.
4. Check the result on the tablet. If signature, device, version or partition verification fails, stop and save the error message. After a successful installation, reboot into the system and allow the first boot to finish. Do not modify boot images on the new slot before rebooting.
5. Switching from another ROM may erase data. If your system, recovery or firmware base differs, confirm the migration procedure for your device first.

### Flash from Windows

Extract the entire `9008_fastboot` archive to a new folder with a short ASCII path. Allow 30 GB of free space on an NTFS volume. Do not mix files from older builds or reuse a merged `super.img`.

- **Fastboot** requires permission to write all target partitions. Check the connection with `fastboot devices`, then run `flash_fastboot.bat` and select a variant. The script merges the parts of `super`, writes the boot and system partitions and activates slot A. It does not install the PCR_184 firmware base for you. If a step fails, do not switch slots or force a reboot.
- **9008** requires compatible drivers, firmware and a way to recover the device. It rewrites the partition table and firmware, writes empty `metadata`, and erases `userdata` (first boot auto-formats `/data` to full storage capacity; **all user data will be erased**). Confirm your backup and model, and connect only the target tablet. Run `flash_9008.bat` (trilingual CN/EN/RU menu), select language and variant, and check the 9008 COM port in Windows Device Manager. If the handshake or a write fails, save the full output and stop.
- Choose a language first (`[1] 简体中文 / [2] English / [3] Русский`, Enter uses OS default), then choose **1** for no root or **2** for SukiSU. Keep the cable connected while writing. Never mix `init_boot` and `vbmeta` from different variants.

The packages were verified offline. Flashing was not tested in every device state. When reporting a problem, include your model, previous build, installation method, failing step and USB port. Remove device identifiers and personal information from logs before sharing.

<a id="ru"></a>
## Русский · Установка

**Только для TB321FU. В основе сборки лежит прошивка PCR_184. Заранее сохраните содержимое внутренней памяти, данные приложений и резервные коды двухфакторной аутентификации. Скрипт 9008 перезаписывает разделы `userdata` и `metadata`. Рассчитывайте на полное удаление пользовательских данных.**

Проверьте модель планшета, базовую прошивку и состояние загрузчика. Если у вас другое поколение планшета, другая базовая прошивка или вы сомневаетесь в совместимости, остановитесь. Не понижайте версию прошивки, не разблокируйте и не блокируйте загрузчик повторно только ради установки этой сборки. Неофициальные образы подписаны тестовыми ключами AOSP. Заводской подписи Lenovo у них нет.

### Какой файл выбрать

- ZIP с обозначениями `rec` и `no_ksu` не содержит встроенного root-доступа. Вариант `rec` с пометкой `sukisu` включает SukiSU Nova. Расширенные права повышают риски и могут повлиять на совместимость приложений.
- Архив `9008_fastboot` для Windows содержит оба варианта. Выберите один способ установки и один вариант. Не устанавливайте этот архив через Recovery.
- `recovery.img` — отдельный образ среды восстановления. Если у вас уже есть совместимая Recovery, прошивать его отдельно не нужно. Архив исходного кода и пакет навыка для ИИ предназначены для разработчиков.

Сверьте контрольную сумму скачанного файла со значением из `SHA256SUMS.txt`, полученного из доверенного источника. В PowerShell выполните `Get-FileHash -Algorithm SHA256 -LiteralPath '.\filename.zip'`, подставив имя файла. Если суммы не совпадают, остановитесь.

### Обновление с совместимой сборки kirby

1. Если на планшете установлены совместимая сборка kirby и подходящая Recovery, используйте полный ZIP с пометкой `rec`. Зарядите планшет и установите на компьютер Android SDK Platform-Tools.
2. Загрузитесь в Recovery. Кнопками громкости перемещайтесь по меню, кнопкой питания подтверждайте выбор. Выберите **Apply update** и, если появится подменю, **Apply from ADB**. Интерфейс Recovery следует языку системы (китайский, английский, русский).
3. Подключите планшет исправным USB-кабелем с поддержкой передачи данных (в режиме Recovery используйте **порт USB-C на длинной стороне** планшета). Выполните `adb devices` и убедитесь, что нужный планшет находится в режиме `sideload`. Выполните `adb sideload "filename.zip"`, подставив имя выбранного архива `rec`. Распаковывать его не нужно.
4. Проверьте результат на экране планшета. При ошибке проверки подписи, модели, версии или раздела остановитесь и сохраните сообщение об ошибке. После успешной установки перезагрузите планшет в систему и дождитесь завершения первой загрузки. До перезагрузки не изменяйте загрузочные образы в новом слоте.
5. При переходе с другой прошивки данные могут быть удалены. Если текущая система, Recovery или базовая прошивка отличаются, сначала уточните порядок перехода для вашего устройства.

### Прошивка с компьютера под Windows

Распакуйте весь архив `9008_fastboot` в новую папку с коротким путём из латинских букв без пробелов. Рекомендуется иметь 30 ГБ свободного места на томе NTFS. Не добавляйте файлы от предыдущих сборок и не используйте ранее собранный `super.img`.

- **Fastboot** подходит только для устройств, на которых разрешена запись во все нужные разделы. Проверьте подключение командой `fastboot devices`, запустите `flash_fastboot.bat` и выберите вариант. Скрипт объединит части `super`, запишет загрузочные и системные разделы и активирует слот A. Базовую прошивку PCR_184 он не устанавливает. При ошибке не переключайте слот и не выполняйте принудительную перезагрузку.
- **9008** требует подходящих драйверов, совместимой базовой прошивки и возможности восстановить устройство. Скрипт перезаписывает таблицу разделов и прошивку, записывает пустой `metadata` и очищает `userdata` (при первой загрузке `/data` автоматически форматируется на весь реальный объём памяти; **все данные будут удалены**). Проверьте резервную копию и модель. Подключите только нужный планшет, запустите `flash_9008.bat` (меню на CN/EN/RU), выберите язык и вариант и сверьте номер COM-порта 9008 в диспетчере устройств Windows. Если не удалось установить связь или записать данные, сохраните весь вывод и прекратите попытки.
- Сначала выберите язык (`[1] 简体中文 / [2] English / [3] Русский`, Enter — язык системы), затем выберите **1** для версии без root или **2** для SukiSU. Не отключайте кабель во время записи. Не смешивайте `init_boot` и `vbmeta` от разных вариантов.

Целостность пакетов проверена без установки на планшет. Прошивка на устройстве тестировалась не во всех конфигурациях. При сообщении об ошибке укажите модель, предыдущую сборку, способ установки, этап сбоя и использованный USB-порт. Перед отправкой журналов удалите идентификаторы устройства и личные данные.
