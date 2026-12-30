# R14.1_20261230 · TB321FU

[Google Drive](https://drive.google.com/drive/folders/1IzKcYWIFmvRgw8yz1DQoUhyT7AH2qEiK) · [Source map](SOURCES.md) · [Checksums](R14.1_20261230.sha256)

## 中文

1. 在已配置 Android 16 编译环境的 Ubuntu 24.04 x86_64 上操作。WSL 2 请用 Linux 主目录。准备 Git、Git LFS、repo、Python 3、Java 和 OpenSSL，配置 Git 用户名和邮箱。为完整源码和编译输出预留数百 GB 空间。
2. 从上方链接把 `kirby_srcbundle_R14.1_20261230.tar.gz` 下载到 `~/Downloads`。执行下方 A，校验原包并在本地补齐文件。不需要安装技能。
3. 确认 `$TOP` 指向全新空目录，再执行 B。脚本会联网同步源码，应用 R14.1 修改，编译并生成两种卡刷包和 recovery。脚本文件名里的 v10 沿用旧命名。输出在 `$TOP/_work/out_R14.1_packaged`。
4. 只有需要制作线刷包时才执行 C。先把同版本 9008 ZIP 放到下载目录，校验后从中提取模板。脚本使用公开测试密钥，产物不能当作私钥签名的正式升级包。校验失败时请停止，核对文件和版本。

## English

1. Use an Android 16 build host on Ubuntu 24.04 x86_64. On WSL 2 use the Linux home directory. Install Git, Git LFS, repo, Python 3, Java and OpenSSL, configure your Git identity and allow several hundred GB for sources and outputs.
2. Save `kirby_srcbundle_R14.1_20261230.tar.gz` from Drive in `~/Downloads`. Run A to verify the archive and assemble local inputs. No AI tools are required.
3. Choose a fresh empty directory for `$TOP`. Run B to fetch sources, apply patches, build and package both recovery ZIP variants and recovery.img in `$TOP/_work/out_R14.1_packaged`. The v10 script names are historical.
4. For an optional flashing archive, download the R14.1 9008 ZIP into the same directory and run C to verify it and extract the template. Packaging uses public test keys. Do not rely on them for private release signing. Stop on checksum errors and verify the release version.

## Русский

1. Подготовьте среду сборки Android 16 на Ubuntu 24.04 x86_64. В WSL 2 используйте домашний каталог Linux. Установите Git, Git LFS, repo, Python 3, Java и OpenSSL, укажите имя и почту в Git. Для исходников и сборки потребуется несколько сотен ГБ.
2. Скачайте с Google Диска `kirby_srcbundle_R14.1_20261230.tar.gz` в `~/Downloads`. Выполните блок A для проверки архива и подготовки локальных файлов. Инструменты ИИ не требуются.
3. Укажите новый пустой каталог в `$TOP`. Блок B загрузит исходники, применит изменения R14.1 и соберёт два ZIP для установки через recovery и образ recovery.img в `$TOP/_work/out_R14.1_packaged`. В названиях скриптов сохранено обозначение v10.
4. Для дополнительного пакета прошивки скачайте ZIP R14.1 для 9008 в тот же каталог. Блок C проверит архив и извлечёт шаблон. Используются общедоступные тестовые ключи. Они не подходят для защищённой подписи релиза. При ошибке проверки остановитесь и проверьте версию файлов.

## A · 校验 / Verify / Проверка

```bash
git clone --branch R14.1_20261230 https://github.com/long45343/Kirby_Crd.git
cd Kirby_Crd
export TOP="$HOME/kirby-r14.1"
python3 scripts/import_assets.py "$HOME/Downloads/kirby_srcbundle_R14.1_20261230.tar.gz" &&
bash scripts/prepare_v10.sh --dry-run "$TOP"
```

## B · 编译 / Build / Сборка

```bash
JOBS=4 bash scripts/prepare_v10.sh "${TOP:?}" &&
bash scripts/build_v10.sh "$TOP" 8 &&
bash scripts/package_v10.sh --dry-run "$TOP" &&
bash scripts/package_v10.sh "$TOP" "" "$TOP/_work/out_R14.1_packaged" R14.1_20261230
```

## C · 可选 / Optional / Дополнительно · Fastboot + 9008

```bash
zip=crDroid12_kirby_9008_fastboot_R14.1_20261230_Unofficial.zip
grep -F "  $zip" R14.1_20261230.sha256 | (cd "$HOME/Downloads" && sha256sum -c -) &&
python3 scripts/extract_pkgbase.py "$HOME/Downloads/$zip" .local/fastboot_9008_template &&
bash scripts/package_v10.sh --format 9008 --no-extras "${TOP:?}" "" "$TOP/_work/out_R14.1_9008" R14.1_20261230
```
