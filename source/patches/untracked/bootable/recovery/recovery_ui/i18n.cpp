/*
 * Copyright (C) 2026 crDroid Android Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

#include "recovery_ui/i18n.h"

#include <ctype.h>
#include <string.h>

#include <atomic>

namespace {

struct I18nEntry {
  const char* en;
  const char* zh;
  const char* ru;
};

constexpr I18nEntry kEntries[] = {
    // Main menu
    {"Reboot system now", "立即重启系统", "Перезагрузить систему"},
    {"Apply update", "应用更新", "Применить обновление"},
    {"Factory reset", "恢复出厂设置", "Сброс настроек"},
    {"Advanced", "高级选项", "Дополнительно"},

    // Advanced menu
    {"Advanced options", "高级选项", "Дополнительные параметры"},
    {"Enter fastboot", "进入 Fastboot", "Перейти в Fastboot"},
    {"Reboot to bootloader", "重启到 Bootloader", "Перезагрузить в Bootloader"},
    {"Reboot to recovery", "重启到 Recovery", "Перезагрузить в Recovery"},
    {"Mount/unmount system", "挂载/卸载 system 分区", "Монтировать/размонтировать system"},
    {"View recovery logs", "查看 Recovery 日志", "Просмотр журналов Recovery"},
    {"Enable ADB", "启用 ADB", "Включить ADB"},
    {"Switch slot", "切换启动槽位", "Сменить слот загрузки"},
    {"Run graphics test", "运行图形测试", "Запустить тест графики"},
    {"Run locale test", "运行语言测试", "Запустить тест локали"},
    {"Enter rescue", "进入救援模式", "Режим восстановления"},
    {"Power off", "关机", "Выключить"},

    // Wipe menu
    {"Format data/factory reset", "格式化数据/恢复出厂设置", "Очистить данные / сброс"},
    {"Format cache partition", "格式化 cache 分区", "Форматировать cache"},
    {"Format system partition", "格式化 system 分区", "Форматировать system"},

    // Common buttons / items
    {" No", " 否", " Нет"},
    {" Yes", " 是", " Да"},
    {" Cancel", " 取消", " Отмена"},
    {"Cancel", "取消", "Отмена"},
    {"Continue", "继续", "Продолжить"},
    {" Format data", " 格式化数据", " Форматировать данные"},
    {" Reboot system now", " 立即重启系统", " Перезагрузить систему"},
    {" Power off", " 关机", " Выключить"},
    {"Back", "返回", "Назад"},

    // Apply update / logs / slot
    {"Apply from ADB", "通过 ADB Sideload 刷入", "Установить через ADB"},
    {"Choose from virtiofs", "从 virtiofs 选择", "Выбрать из virtiofs"},
    {"Select file to view", "选择要查看的文件", "Выберите файл для просмотра"},
    {"Choose which slot to boot into on next boot.", "请选择下次启动要使用的槽位。", "Выберите слот для следующей загрузки."},

    // Confirmations & warnings
    {"To install additional packages, you need to reboot recovery first",
     "要继续安装其他刷机包，需要先重启 Recovery。",
     "Для установки дополнительных пакетов нужно перезагрузить Recovery."},
    {"Do you want to reboot to recovery now?",
     "现在重启到 Recovery 吗？",
     "Перезагрузить в Recovery сейчас?"},
    {"Signature verification failed",
     "签名校验失败",
     "Ошибка проверки подписи"},
    {"This package will downgrade your system",
     "此刷机包将会降级当前系统",
     "Этот пакет понизит версию системы"},
    {"Install anyway?",
     "仍要继续安装吗？",
     "Всё равно установить?"},
    {"WARNING: Security patch level downgrade detected. This may require formatting data. Device may brick if hardware rollback protection is enabled. ",
     "警告：检测到安全补丁级别降级，可能需要格式化数据。若启用了硬件防回滚保护，可能导致无法开机。",
     "ВНИМАНИЕ: обнаружено понижение уровня безопасности. Может потребоваться сброс данных или устройство не загрузится."},
    {"Format user data?",
     "确定要格式化用户数据吗？",
     "Форматировать данные пользователя?"},
    {"This includes internal storage.",
     "这将清空内部存储空间。",
     "Внутренняя память будет очищена."},
    {"THIS CANNOT BE UNDONE!",
     "此操作无法撤销！",
     "ЭТО ДЕЙСТВИЕ НЕОБРАТИМО!"},
    {"Format cache?",
     "确定要格式化 cache 分区吗？",
     "Форматировать раздел cache?"},
    {"Format system?",
     "确定要格式化 system 分区吗？",
     "Форматировать раздел system?"},
    {"  THIS CAN NOT BE UNDONE!",
     "  此操作无法撤销！",
     "  ЭТО ДЕЙСТВИЕ НЕОБРАТИМО!"},
    {"Overwrite in-progress update?",
     "覆盖正在进行的更新？",
     "Перезаписать текущее обновление?"},
    {"An update may already be in progress. If you proceed, the existing OS may not longer boot, and completing an update via ADB will be required.",
     "可能已有更新正在进行中。若继续操作，现有系统可能无法启动，需要通过 ADB 完成更新。",
     "Возможно, обновление уже выполняется. При продолжении система может не загрузиться и потребуется завершить обновление через ADB."},
    {"WARNING: Previous installation has failed.",
     "警告：上一次安装已失败。",
     "ВНИМАНИЕ: предыдущая установка не удалась."},
    {"  Your device may fail to boot if you reboot now.",
     "  现在重启可能导致设备无法开机。",
     "  Перезагрузка сейчас может помешать запуску устройства."},
    {"  Your device may fail to boot if you power off now.",
     "  现在关机可能导致设备无法开机。",
     "  Выключение сейчас может помешать запуску устройства."},
    {"  Confirm reboot?",
     "  确认继续操作吗？",
     "  Подтвердить?"},
    {"Can't load Android system. Your data may be corrupt. If you continue to get this message, you may need to perform a factory data reset and erase all user data stored on this device.",
     "无法加载 Android 系统，您的数据可能已损坏。若持续出现此提示，可能需要执行恢复出厂设置并清除设备上的所有用户数据。",
     "Не удаётся загрузить систему Android. Данные могут быть повреждены. Если сообщение повторяется, может потребоваться сброс настроек."},
    {"Try again", "重试", "Повторить"},
    {"Factory data reset", "恢复出厂设置", "Сброс до заводских настроек"},

    // Fastbootd
    {"Enter recovery", "进入 Recovery", "Перейти в Recovery"},
    {"Android Fastboot", "Android Fastboot", "Android Fastboot"},

    // Navigation help lines
    {"Use the volume up/down keys to navigate.",
     "使用音量加/减键上下移动。",
     "Кнопки громкости вверх/вниз — навигация."},
    {"Use the power key to select.",
     "按电源键确认选择。",
     "Кнопка питания — выбор."},
    {"Any button cycles highlight.",
     "按任意键切换选中项。",
     "Любая кнопка переключает пункт."},
    {"Long-press activates.",
     "长按执行当前操作。",
     "Долгое нажатие — подтверждение."},
    // Submenus, sideload, storage, slot, status & info lines
    {"ADB Sideload", "ADB Sideload 刷入", "Установка через ADB (Sideload)"},
    {"Rescue mode", "救援模式", "Режим восстановления"},
    {"Choose a package to install:", "请选择要安装的刷机包：", "Выберите пакет для установки:"},
    {"Choose from ", "从存储选择：", "Выбрать из "},
    {"Slot A", "槽位 A", "Слот A"},
    {"Slot B", "槽位 B", "Слот B"},
    {"Reason: ", "原因：", "Причина: "},
    {"Current item: ", "当前项：", "Пункт: "},
    {"bytes", "字节", "байт"},
    {"Version ", "版本：", "Версия: "},
    {"Product name - ", "设备代号：", "Устройство: "},
    {"Active slot: ", "当前活动槽位：", "Активный слот: "},
    {"Bootloader version - ", "Bootloader 版本：", "Версия Bootloader: "},
    {"Baseband version - ", "基带版本：", "Версия модема: "},
    {"Serial number - ", "序列号：", "Серийный номер: "},
    {"Secure boot - ", "安全启动：", "Secure Boot: "},
    {"HW version - ", "硬件版本：", "Версия железа: "},
    {"Serial #: ", "序列号：", "Серийный №: "},
    {"yes", "是", "да"},
    {"no", "否", "нет"},
    {"\n\nNow send the package you want to apply\nto the device with \"adb sideload <filename>\"...\n",
     "\n\n请在电脑端执行 \"adb sideload <文件名>\" 发送要刷入的更新包...\n",
     "\n\nОтправьте пакет с ПК командой \"adb sideload <файл>\"...\n"},
    {"\n\nWaiting for rescue commands...\n",
     "\n\n正在等待救援模式命令...\n",
     "\n\nОжидание команд режима восстановления...\n"},
    {"\nTimed out waiting for fuse to be ready.\n\n",
     "\n等待 FUSE 就绪超时。\n\n",
     "\nПревышено время ожидания FUSE.\n\n"},
    {"Switched slot to ", "已切换启动槽位至 ", "Слот переключён на "},
    {"Error changing bootloader boot slot to ", "切换启动槽位失败：", "Ошибка смены слота загрузки на "},
    {"\nInstall completed with status ", "\n安装完成，状态码：", "\nУстановка завершена, статус: "},
    {"\nInstall from ADB complete (status: ", "\nADB 刷入完成（状态码：", "\nУстановка через ADB завершена (статус: "},
    {"Installation aborted.\n", "安装已中止。\n", "Установка прервана.\n"},
    {"Rebooting automatically.\n", "正在自动重启...\n", "Автоматическая перезагрузка...\n"},
    {"Enabled ADB.\n", "已启用 ADB。\n", "ADB включён.\n"},
    {"Mounted /mnt/system.\n", "已挂载 /mnt/system。\n", "Раздел /mnt/system смонтирован.\n"},
    {"Unmounted /mnt/system.\n", "已卸载 /mnt/system。\n", "Раздел /mnt/system размонтирован.\n"},
    {"Virtual A/B: snapshot partitions creation failed.\n",
     "Virtual A/B：创建快照分区失败。\n",
     "Virtual A/B: не удалось создать разделы снимков.\n"},
    {"Shutting down...\n", "正在关机...\n", "Выключение...\n"},
    {"Rebooting to bootloader...\n", "正在重启到 Bootloader...\n", "Перезагрузка в Bootloader...\n"},
    {"Rebooting to recovery/fastboot...\n", "正在重启到 Fastbootd...\n", "Перезагрузка в Fastbootd...\n"},
    {"Rebooting to recovery...\n", "正在重启到 Recovery...\n", "Перезагрузка в Recovery...\n"},
    {"Rebooting to recovery/rescue...\n", "正在重启到救援模式...\n", "Перезагрузка в режим восстановления...\n"},
    {"Partitions may be mounted - rebooting to enter fastboot.",
     "分区可能已挂载，正在重启以进入 Fastboot。",
     "Разделы могут быть смонтированы — перезагрузка в Fastboot."},
    {"Rebooting...\n", "正在重启...\n", "Перезагрузка...\n"},
    {"Formatting ", "正在格式化 ", "Форматирование "},
    {"No /cache partition found.\n", "未找到 /cache 分区。\n", "Раздел /cache не найден.\n"},
    {"\n-- Wiping cache...\n", "\n-- 正在清除缓存...\n", "\n-- Очистка cache...\n"},
    {"Cache wipe complete.\n", "缓存清除完成。\n", "Очистка cache завершена.\n"},
    {"Cache wipe failed.\n", "缓存清除失败。\n", "Ошибка очистки cache.\n"},
    {"\n-- Wiping data...\n", "\n-- 正在清除用户数据...\n", "\n-- Очистка данных...\n"},
    {"Data wipe complete.\n", "数据清除完成。\n", "Очистка данных завершена.\n"},
    {"Data wipe failed.\n", "数据清除失败。\n", "Ошибка очистки данных.\n"},
    {"\n-- Wiping system...\n", "\n-- 正在清除 system 分区...\n", "\n-- Очистка system...\n"},
    {"System wipe complete.\n", "system 分区清除完成。\n", "Очистка system завершена.\n"},
    {"System wipe failed.\n", "system 分区清除失败。\n", "Ошибка очистки system.\n"},
    {"Installing update...\n", "正在安装更新...\n", "Установка обновления...\n"},
    {"Finding update package...\n", "正在查找更新包...\n", "Поиск пакета обновления...\n"},
    {"Verifying update package...\n", "正在校验更新包...\n", "Проверка пакета обновления...\n"},
    {"\n-- Install ", "\n-- 正在安装 ", "\n-- Установка "},
};

std::atomic<int> g_lang{static_cast<int>(RecoveryLang::EN)};
std::atomic<uint32_t> g_lang_gen{0};

}  // namespace

void RecoveryI18nSetLocale(const std::string& locale) {
  RecoveryLang next = RecoveryLang::EN;
  if (locale.size() >= 2) {
    const char c0 = static_cast<char>(tolower(static_cast<unsigned char>(locale[0])));
    const char c1 = static_cast<char>(tolower(static_cast<unsigned char>(locale[1])));
    if (c0 == 'z' && c1 == 'h') {
      next = RecoveryLang::ZH;
    } else if (c0 == 'r' && c1 == 'u') {
      next = RecoveryLang::RU;
    }
  }
  g_lang.store(static_cast<int>(next), std::memory_order_release);
  g_lang_gen.fetch_add(1, std::memory_order_release);
}

RecoveryLang RecoveryI18nGetLang() {
  return static_cast<RecoveryLang>(g_lang.load(std::memory_order_acquire));
}

uint32_t RecoveryI18nGeneration() {
  return g_lang_gen.load(std::memory_order_acquire);
}

const char* RecoveryI18nTr(const char* en) {
  if (en == nullptr) {
    return "";
  }
  const RecoveryLang lang = RecoveryI18nGetLang();
  if (lang == RecoveryLang::EN) {
    return en;
  }
  for (const auto& entry : kEntries) {
    if (strcmp(entry.en, en) == 0) {
      return (lang == RecoveryLang::ZH) ? entry.zh : entry.ru;
    }
  }
  return en;
}
