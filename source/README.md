# Y700 2025 · crDroid 12.14 · R12_20261223

本包用于从固定的上游提交重建 TB321FU（kirby）的 Android 16 源码树。包含 R12 所需的累计修改，无需先应用旧版增量包。它不含完整 Android 源码，首次同步需要访问上游仓库。

## 内容

- manifest-pinned.xml 固定 1,185 个 Git 仓库。revisions.txt 列出 40 个修改仓及独立核对的 kernel-misc 仓。
- patches 下有设备树、vendor 和另外 38 个仓库的补丁，共 224 项受版本控制的文件变更。untracked 存放 75 个新增文件。按仓映射见 patches/projects/INDEX.tsv。
- files 包含构建依赖及打包所需的外部文件。SukiSU Nova 使用官方 APK 35000-6 提取的启动程序与模块，模块标识为 v3.0.0-a900f6d8@release。两者均已与 12 月 22 日测试包中的文件逐字节比对。
- CHANGELOG.md 说明本次更新。SHA256SUMS.txt 校验包内文件。

## 使用方法

在 Linux 文件系统解压后，进入 srcbundle_R12_20261223 目录，运行 `bash apply.sh --self-check`。已有匹配全部提交的干净源码树时，运行 `bash apply.sh "$HOME/crdroid12"`。遇到已有修改请停止并保留工作区。

从零同步建议使用同版 y700-kirby 技能包，内含完全相同的增量包。进入解压后的 y700-kirby 目录，依次执行以下命令。第一个命令会自动应用补丁，目标目录必须为空或尚未创建。

```bash
bash scripts/prepare_v10.sh "$HOME/crdroid12"
bash scripts/build_v10.sh "$HOME/crdroid12"
bash scripts/package_v10.sh "$HOME/crdroid12" "$PWD/assets/fastboot_9008_template" "$HOME/crdroid12/_work/out_R12_20261223" R12_20261223
```

脚本保留历史文件名。构建目标为 lineage_kirby-bp4a-user。完整打包脚本输出两份 OTA、一份二合一线刷包、Recovery、源码归档与校验文件。发行说明和技能 ZIP 另行制作。

发布时逐仓验证补丁重放并比对新增文件，未重新联网同步并执行全量编译。重建依赖远端提交、工具链和环境，生成时间、压缩方式和签名等可能影响文件哈希。此次公开构建不包含工作目录中的 Python 缓存和临时删除的六个预编译工具链接。
