# Lenovo Legion Y700 2025 · CHANGELOG

**TB321FU / kirby** · crDroid 12.14 · Android 16 · Unofficial

[简体中文](#zh) · [English](#en) · [Русский](#ru)　|　[README.md](README.md)

<a id="zh"></a>
## 简体中文

### R13 · 2026-12-26

本版基于 2026-12-25 22:26 的 `user` 构建，已完成实机验收（`HA282D83`，Enforcing，零崩溃、零系统/HAL SELinux 拒绝）。以下变化以 12 月 23 日的 R12 发布版为基准。

#### 拯救者专属设置与游戏空间整合

- 系统设置一级菜单新增「拯救者专属设置」（英文 `Legion Pad`），采用原生 Android 16 Material You Expressive 界面；同步提供旁路供电、户外高亮与性能模式三个快捷设置磁贴。
- 将 GameSpace 配置整合进「拯救者专属设置」并移除重复桌面图标；支持自定义添加任意应用，按游戏独立配置性能调度、旁路供电、游戏触控模式、边缘防误触与自动勿扰。游戏库调整至页面底部并在进入时同步加载，避免画面跳动。
- 游戏内悬浮面板新增「旁路供电」与「触控增强」两个实时开关磁贴，状态与系统设置双向同步。
- 新增显示设置（2 档户外高亮，支持息屏自动关闭；CABC 动态背光）与配件设置（手写笔按键映射快捷入口、手写笔屏幕扫描、手写笔防手掌误触、磁吸保护套休眠/唤醒开关、双击亮屏）。
- 按 `/proc/game_mode` 底层实际 2-bit 语义拆分控制：游戏触控模式（`BIGPALM_GAME`）与手写笔防手掌误触（`BIGPALM_PEN`）独立开关，同时开启时自动组合下发；修正了专属设置子页返回时误退出至 crDroid 设置的问题。

#### 旁路供电、充电上限与双电芯电池养护

- 在 `system_server` 中新增统一仲裁服务 `KirbyChargingController`，管理旁路供电（手动开关、游戏自动开启、游戏内临时覆盖、拔线自动关闭、低电量自动恢复充电）和充电上限（80% / 85% / 90%，带 5% 回差）。所有界面入口只读写安全设置项，由 `system_server` 统一写内核节点；拔线、关机与重启时自动恢复正常充电。
- 移除原 LineageOS 充电控制服务（`vendor.lineage.health-service.default`）。「设置 → 电池」直接跳转至「电池养护与健康」（实时展示 FG1 / FG2 双电芯健康度、循环次数、电压、温度与充电功率）及「游戏旁路供电」。

#### 双 USB-C 数据切换与冲突提醒

- 使用源码编译的 `ucsi_glink.ko` 动态解析 TLMM GPIO 58，恢复短边（C2）USB2 D+/D- 数据与 OTG 路由，避免与功放复位引脚冲突。
- 在 `UsbService` 中新增 `DualUsbConflictNotifier` 监听 `/devices/virtual/douusb/usbc1c2`；当两个 USB-C 接口同时接入数据设备时弹出 16:10 图示提醒（保持长边数据通信，短边暂停数据并仅供电）。

#### Recovery 多语言与长边 USB 修复

- Recovery 读取 `/metadata/ota/recovery_locale` 中的系统语言，支持简体中文与俄语界面（含二级菜单及刷机输出）。
- Recovery 内固定锁定 USB 数据通路至长边（C1，`dpdm_gpio_switch_enabled=0`），并在 `boot_adsp` 完成后以及进入 ADB / Sideload 时执行 `none → peripheral` 软重插，解决插着线进 Recovery 需拔插才能识别的问题。

#### 说明

本版发布目录不包含更新后的 `srcbundle` 源码快照归档（如需从零复现可另行导出）。

### R12 · 2026-12-23

本版沿用 12 月 22 日的关机充电修订构建。以下变化以 12 月 18 日的 R11 公开源码快照为基准，部分游戏调度功能也曾出现在后期 R11 测试版中。

#### 小窗和多任务

- 从应用底部继续上滑，看到“松手进入小窗”后松手。最近任务页也可直接打开小窗。桌面、最近任务本身和分组任务不触发这个上滑手势。
- 小窗可拖至屏幕两侧隐藏，点侧边把手恢复。按应用、用户和横竖屏分别记住位置与大小。
- 调整窗口缩放范围、边缘吸附和动画交接。桌面提前读取小窗位置，等窗口内容就绪后再交接画面。
- 调整主屏与小窗之间的输入法焦点切换。键盘弹起时小窗尝试上移，收起后恢复位置。

#### 显示、触感与性能

- 提高室内自动亮度，增亮等待从 2 秒缩短至 1.2 秒。校正常规背光曲线，打开 HDR 相关显示配置。实际 HDR 效果取决于应用、片源和显示链路。
- 缩短通知、长按和虚拟按键振动。滑块反馈随进度变化，上滑进入小窗时增加分段触感。
- GameSpace 的均衡、性能和省电模式联动 CPU 调度、内存和缓存频率设置。退出游戏或重新启动 GameSpace 时恢复日常策略。
- 安装应用时采用 speed-profile 编译策略，按使用配置优化热点代码。

#### 充电与恢复模式

- 补充关机充电所需的固件挂载、ADSP 启动和电量读取等待流程。
- 调整 Recovery 显示方向，关闭触控，使用音量键和电源键操作。调整 USB 初始化和 ADB Sideload 重连时序。

#### 已知情况

系统配置服务会重复记录连接失败。USB 拔插时观察到双角色恢复报错，满电拔线时有一次耗电统计事件乱序。尚未确认这些现象会影响实际充电或日常使用。双口 OTG、关机充电和长时间待机仍需更多实机反馈。

### v11（R11）

- 在支持的路由器上，WPA2-PSK 网络可直接使用单链路 Wi-Fi 7（802.11be），无需 Root 模块。实际协商速率取决于路由器和信号条件。
- 校准 90、120、144 和 165 Hz 下的画面合成时序，更新显示线程调度，在性能提示服务中加入 165 Hz 档位。
- 新增单行最近任务开关，平板默认开启。人脸解锁的强认证及闲置超时调整为 72 小时。
- 增加后台剪贴板读取白名单。获准应用可在后台静默读取剪贴板，请只允许可信应用。
- 恢复原生 Bionic 运行库，移除部分冗余组件和 GameSpace 未使用的输入权限，改善游戏兼容性。

### v10

- 更新自动亮度曲线，调整中国大陆网络连通性检测和时间同步服务器。
- 修正双马达校准文件的访问标签和振动服务注册方式。
- 启用 6 GiB LZ4 压缩内存、TCP BBR 和 FQ，调整内核后台任务调度与节能配置。
- 统一平台和分区声明的安全补丁日期为 2026-11-05，移除硬编码的原厂构建指纹。

### v9

- 横屏锁屏界面完全展开通知栏所需的拖动距离从 200 dp 缩短至 120 dp。横屏快捷设置的最大行数从 3 行提高到 5 行。
- 解决输入法库、振动服务和 Google 配置文件重复打包的问题，修正打包工具处理缺失的 `vendor_dlkm` 条目时的错误。
- 调整启动验证镜像的生成流程，打包时加入 184 固件的 `pvmfw` 镜像。

<a id="en"></a>
## English

### R13 · 2026-12-26

This release is packaged from the verified `user` build dated 2026-12-25 22:26 (Enforcing, 0 crashes and 0 system/HAL SELinux denials on `HA282D83`). Changes are listed relative to the December 23 R12 release.

#### Legion Pad settings & Game Space integration

- Added a top-level **Legion Pad** (`拯救者专属设置`) entry in Settings with native Android 16 Material You Expressive UI, along with Quick Settings tiles for bypass charging, outdoor HBM and performance mode.
- Consolidated Game Space settings inside Legion Pad settings and removed the duplicate launcher icon. Supports adding any app with per-game performance profile, bypass charging, game touch mode, edge rejection and auto Do Not Disturb. Moved the game library to the bottom with synchronous loading to avoid layout shifts on open.
- Added live Bypass Charging and Touch Boost tiles to the in-game floating panel, synced bidirectionally with system settings.
- Added Display controls (2-level outdoor HBM with auto-off on sleep, CABC adaptive backlight) and Stylus & Cover controls (shortcut to stylus button mapping, stylus screen scanning, stylus palm rejection, magnetic cover sleep/wake toggle and double-tap to wake).
- Updated `/proc/game_mode` handling to match its actual 2-bit hardware meaning: game touch mode (`BIGPALM_GAME`) and stylus palm rejection (`BIGPALM_PEN`) are controlled independently and combined automatically when both are enabled. Fixed Back navigation in subpages unexpectedly exiting back to crDroid Settings.

#### Bypass charging, charge limit & dual-cell battery care

- Added the `KirbyChargingController` single arbiter in `system_server` to manage bypass charging (manual, auto-in-game, in-game override, auto-off on unplug and low-battery resume threshold) and charge limit (80/85/90% with 5% hysteresis). All UI entry points only read/write Secure settings while `system_server` is the sole writer to kernel nodes, automatically restoring normal charging on unplug, shutdown and reboot.
- Removed the LineageOS charging control service (`vendor.lineage.health-service.default`). Settings → Battery now links directly to Battery care & dual-cell health (live FG1/FG2 SOH, cycle count, voltage, temperature and charging wattage) and Game bypass charging.

#### Dual USB-C routing & conflict alert

- Source-built `ucsi_glink.ko` dynamically resolves TLMM GPIO 58 to restore short-edge (C2) USB2 D+/D- data and OTG routing without colliding with the audio amp reset GPIO.
- Added `DualUsbConflictNotifier` in `UsbService` monitoring `/devices/virtual/douusb/usbc1c2`; shows a 16:10 illustrated dialog when data devices are attached to both ports at the same time (long-edge remains active while short-edge pauses data).

#### Recovery localization & long-edge USB fix

- Recovery reads the system locale from `/metadata/ota/recovery_locale` and supports Simplified Chinese and Russian interfaces (including submenus and updater output).
- Locks Recovery USB data routing to the long-edge port (C1, `dpdm_gpio_switch_enabled=0`) and runs a `none -> peripheral` soft replug after `boot_adsp` and when entering ADB or Sideload, fixing pre-plugged cables requiring a manual replug to enumerate.

#### Note

This release folder does not bundle an updated `srcbundle` source snapshot archive; it can be exported separately if needed.

### R12 · 2026-12-23

This release uses the December 22 build with the offline charging changes. The comparison is against the December 18 R11 source snapshot. Some GameSpace changes also appeared in later R11 test builds.

#### Floating windows and multitasking

- Swipe up from the bottom of an app and release when the floating window prompt appears. You can also open an app in a floating window from Recents. The gesture excludes Home, Recents itself and grouped tasks.
- Drag a window to either edge to hide it. Tap the side handle to bring it back. The system remembers size and position separately for each app, user and screen orientation.
- Adjusted resizing and edge snapping. The launcher now looks up the target position in advance and waits for the window content before completing the transition.
- Improved keyboard focus when switching between the main screen and a floating window. The window tries to move above the keyboard and returns when the keyboard closes.

#### Display, haptics and performance

- Raised automatic brightness indoors and shortened the delay before brightening from 2 to 1.2 seconds. Recalibrated the standard backlight curve and enabled HDR settings. HDR playback still depends on the app, content and display pipeline.
- Shortened vibrations for notifications, long presses and navigation buttons. Slider feedback varies with position. The swipe gesture gives feedback at each stage.
- GameSpace now adjusts CPU scheduling and memory and cache frequencies for Balanced, Performance and Battery Saver modes. Leaving a game or restarting GameSpace restores the everyday profile.
- App installation now uses `speed-profile` to optimize frequently executed code.

#### Charging and recovery

- Updated firmware mounting, ADSP startup and the wait for battery readings when charging with the tablet powered off.
- Rotated the Recovery interface and disabled touch input. Use the volume and power buttons. Adjusted USB initialization and ADB Sideload reconnection timing.

#### Known issues

The system configuration service logs repeated connection failures. Logs also showed USB dual-role errors on reconnect and one out-of-order battery history event when unplugging at full charge. We have not confirmed any impact on charging or daily use. More testing is needed for OTG on both ports, charging while powered off and extended standby.

### v11 (R11)

- Enabled single-link Wi-Fi 7 (802.11be) on WPA2-PSK networks with compatible routers, without a root module. Link speed depends on the router and signal.
- Tuned frame composition at 90, 120, 144 and 165 Hz, adjusted display thread scheduling and added 165 Hz support to the power hint service.
- Added a single-row Recents option, enabled by default on tablets. Set the strong authentication and inactivity timeouts for face unlock to 72 hours.
- Added a background clipboard allowlist. Approved apps can read the clipboard silently in the background. Only allow apps you trust.
- Restored stock Bionic, removed redundant components and dropped unused GameSpace input permissions to improve game compatibility.

### v10

- Updated the automatic brightness curve, connectivity checks and time servers for mainland China.
- Corrected access labels for both vibration motors’ calibration files and fixed vibration service registration.
- Enabled 6 GiB of LZ4-compressed ZRAM, TCP BBR and FQ. Tuned kernel scheduling for background work and power savings.
- Aligned the platform and partition security patch dates at 2026-11-05 and removed the hardcoded stock firmware fingerprint.

### v9

- Reduced the drag distance to fully expand the notification shade on the landscape lock screen from 200 dp to 120 dp. Raised the limit for landscape Quick Settings from three rows to five.
- Resolved duplicate keyboard library, vibration service and Google configuration entries. Fixed a packaging error when the `vendor_dlkm` entry was missing.
- Updated the verified boot packaging process to include the `pvmfw` image from firmware 184.

<a id="ru"></a>
## Русский

### R13 · 2026-12-26

Выпуск собран на основе проверенной `user`-сборки от 2026-12-25 22:26 (Enforcing, 0 сбоев и 0 отказов SELinux со стороны системы/HAL на `HA282D83`). Изменения приведены относительно выпуска R12 от 23 декабря.

#### Настройки Legion Pad и интеграция Game Space

- В главное меню Настроек добавлен пункт **Legion Pad** (`拯救者专属设置`) в нативном стиле Android 16 Material You Expressive, а также плитки быстрых настроек для обходной зарядки, уличной яркости HBM и режима производительности.
- Параметры Game Space объединены внутри настроек Legion Pad, дублирующийся значок в лаунчере убран. Можно добавлять любые приложения и задавать для каждой игры профиль производительности, обходную зарядку, игровой режим касания, защиту краёв и авто «Не беспокоить». Библиотека игр перенесена вниз и загружается синхронно, чтобы список не смещал интерфейс при открытии.
- В плавающую игровую панель добавлены переключатели обходной зарядки и игрового касания с двусторонней синхронизацией с системными настройками.
- Добавлены разделы «Экран» (2 уровня уличной яркости HBM с автоотключением при выключении экрана, адаптивная подсветка CABC) и «Стилус и чехол» (переход к настройкам кнопок стилуса, сканирование стилуса, защита от касания ладонью, сон/пробуждение по магнитному чехлу, пробуждение двойным касанием).
- Управление `/proc/game_mode` приведено в соответствие с реальной 2-битной логикой контроллера: игровой режим касания (`BIGPALM_GAME`) и защита от ладони при работе со стилусом (`BIGPALM_PEN`) включаются независимо и автоматически объединяются при одновременной активации. Исправлена ошибка, из-за которой кнопка «Назад» в подразделах закрывала экран и возвращала в настройки crDroid.

#### Обходная зарядка, лимит заряда и две ячейки батареи

- В `system_server` добавлен единый арбитр `KirbyChargingController` для управления обходной зарядкой (ручной режим, авто в играх, переопределение в сессии, отключение при извлечении кабеля, порог возобновления зарядки) и лимитом заряда (80/85/90% с гистерезисом 5%). Все интерфейсы работают только через Secure-настройки, а запись в узлы ядра выполняет исключительно `system_server`, автоматически восстанавливая обычную зарядку при отключении кабеля, выключении и перезагрузке.
- Удалена служба управления зарядкой LineageOS (`vendor.lineage.health-service.default`). Раздел «Настройки → Батарея» ведёт напрямую к странице состояния двух ячеек (FG1/FG2: износ SOH, циклы, напряжение, температура и мощность зарядки) и обходной зарядки.

#### Поддержка двух USB-C и предупреждение о конфликте

- Собранный из исходников модуль `ucsi_glink.ko` динамически определяет TLMM GPIO 58 и восстанавливает передачу данных USB2 D+/D- и OTG на короткой стороне (C2) без конфликта с линией сброса аудиоусилителя.
- В `UsbService` добавлен компонент `DualUsbConflictNotifier`, отслеживающий `/devices/virtual/douusb/usbc1c2`: при одновременном подключении устройств передачи данных к обоим портам показывается диалог со схемой 16:10 (данные остаются на длинной стороне, на короткой временно приостанавливаются).

#### Локализация Recovery и исправление USB

- Recovery считывает системный язык из `/metadata/ota/recovery_locale` и поддерживает интерфейс на упрощённом китайском и русском языках (включая подменю и вывод установщика).
- В Recovery линия данных USB зафиксирована на длинной стороне (C1, `dpdm_gpio_switch_enabled=0`), а после `boot_adsp` и при входе в ADB / Sideload выполняется программное переподключение `none → peripheral`, устраняющее необходимость переподключать кабель вручную.

#### Примечание

В каталоге выпуска R13 нет обновлённого архива исходников `srcbundle`; при необходимости его можно экспортировать отдельно.

### R12 · 2026-12-23

Выпуск основан на сборке от 22 декабря с изменениями в режиме зарядки выключенного планшета. Изменения приведены относительно исходного кода R11 от 18 декабря. Часть настроек GameSpace уже была в поздних тестовых сборках R11.

#### Плавающие окна и многозадачность

- Проведите вверх от нижнего края приложения и отпустите палец, когда появится подсказка об открытии плавающего окна. Открыть окно можно и из списка недавних приложений. На главном экране, в самом списке и для групп приложений этот жест не действует.
- Перетащите окно к левому или правому краю, чтобы скрыть его. Коснитесь бокового ярлыка, чтобы вернуть окно. Размер и положение сохраняются отдельно для каждого приложения, пользователя и ориентации экрана.
- Улучшены изменение размера и привязка к краям. Лаунчер заранее определяет положение окна и завершает анимацию, когда содержимое готово к показу.
- Улучшено переключение фокуса ввода между основным экраном и плавающим окном. При появлении клавиатуры окно по возможности сдвигается вверх, а после её закрытия возвращается на место.

#### Экран, виброотклик и производительность

- Повышена автоматическая яркость в помещении. Задержка перед увеличением яркости сократилась с 2 до 1,2 секунды. Скорректирована кривая подсветки, включены настройки HDR. Воспроизведение HDR зависит от приложения, материала и поддержки во всей цепочке вывода изображения.
- Сокращена вибрация при уведомлениях, долгом нажатии и нажатии экранных кнопок. Сила отклика зависит от положения ползунка. Жест открытия окна сопровождается вибрацией на разных этапах.
- GameSpace меняет настройки планировщика процессора, частоты памяти и кеша для режимов баланса, производительности и энергосбережения. После выхода из игры или перезапуска GameSpace восстанавливается обычный профиль.
- При установке приложений используется режим `speed-profile` для оптимизации часто выполняемого кода.

#### Зарядка и Recovery

- Для зарядки выключенного планшета изменены порядок подключения разделов с прошивкой, запуск ADSP и ожидание данных об уровне заряда.
- Изменена ориентация интерфейса Recovery. Сенсорное управление отключено, используйте кнопки громкости и питания. Скорректированы инициализация USB и задержки при повторном подключении ADB Sideload.

#### Известные проблемы

Служба системной конфигурации периодически сообщает об ошибках подключения. При переподключении USB отмечены ошибки возврата в двухролевой режим. Один раз при отключении кабеля после полной зарядки нарушился порядок записей в статистике батареи. Влияние на зарядку и повседневную работу пока не подтверждено. Требуется дополнительная проверка OTG на обоих портах, зарядки в выключенном состоянии и длительного ожидания.

### v11 (R11)

- На совместимых роутерах доступен Wi-Fi 7 (802.11be) по одному каналу с WPA2-PSK без дополнительных root-модулей. Скорость зависит от роутера и качества сигнала.
- Настроены формирование кадров на 90, 120, 144 и 165 Гц и планирование потоков вывода изображения. В службу управления производительностью добавлена поддержка 165 Гц.
- В списке недавних приложений появился однорядный режим, на планшетах он включён по умолчанию. Для разблокировки по лицу интервалы повторной строгой аутентификации и бездействия увеличены до 72 часов.
- Добавлен список приложений, которым разрешено незаметно читать буфер обмена в фоне. Предоставляйте доступ только доверенным приложениям.
- Для совместимости с играми восстановлена стандартная библиотека Bionic, удалены лишние компоненты и неиспользуемые разрешения GameSpace на управление вводом.

### v10

- Скорректирована кривая автояркости. Обновлены серверы проверки сети и синхронизации времени для материкового Китая.
- Исправлены метки доступа к файлам калибровки обоих вибромоторов и регистрация службы вибрации.
- Включены 6 ГиБ ZRAM со сжатием LZ4, TCP BBR и FQ. Настроены планирование фоновых задач ядра и энергосбережение.
- Для платформы и разделов указана единая дата исправлений безопасности 2026-11-05. Убрана жёсткая привязка к идентификатору заводской сборки.

### v9

- В альбомной ориентации на экране блокировки для полного раскрытия шторки достаточно провести пальцем на 120 dp вместо 200 dp. Максимальное число рядов быстрых настроек увеличено с трёх до пяти.
- Устранено дублирование библиотеки клавиатуры, службы вибрации и конфигурации Google. Исправлена ошибка упаковки при отсутствии записи `vendor_dlkm`.
- При подготовке образов для проверенной загрузки добавлен образ `pvmfw` из прошивки 184.
