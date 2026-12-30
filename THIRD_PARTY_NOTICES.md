# Third-party components in R14.1

The license texts in [LICENSES](LICENSES/) are references for individual components. Consult file headers, LICENSE, COPYING and NOTICE files at the revisions in [sources.tsv](sources.tsv). This summary does not replace those notices.

| Component | Source and scope |
| --- | --- |
| AOSP, LineageOS, crDroid | See [project revisions and patches](PROJECTS.md). Many Android files use [Apache 2.0](LICENSES/Apache-2.0). Check each file for exceptions. |
| Linux | [Kernel source and configuration](SOURCES.md) · [GPL v2](LICENSES/GPL-2). Individual files may specify additional terms. |
| LMOFreeform | [Upstream license](https://github.com/crdroidandroid/android_packages_apps_LMOFreeform/blob/4bbb83b1dd389c74ccaf480d700fcc0fea3fc16e/LICENSE) · [GPL v3](LICENSES/GPL-3). |
| MindTheGapps | [Upstream terms](https://gitlab.com/MindTheGapps/vendor_gapps/-/blob/f8cdcffc2fb9181b8cc5a9b02d4b5908b64e5cdd/LICENSE). Its code license excludes proprietary files. |
| KernelSU | Host tool reference for `ksud` · [v3.3.1](https://github.com/tiann/KernelSU/tree/0c0fdb960178fa12d80d6cbcfdcb6ad8be6a865d). |
| SukiSU Nova | R14.1 uses inputs extracted from the official APK. The module reports `v3.0.0-a900f6d8@release`. The public [v3.0.0 tag](https://github.com/SukiSU-Nova/SukiSU-Nova/tree/v3.0.0) points to a different revision. The exact corresponding module source remains unverified. |
| Lenovo, Qualcomm and other vendors | Firmware, device libraries, proprietary apps and flashing tools may have separate distribution terms. The [local input list](inputs.txt) covers the bundle only. Additional binaries may come from upstream repositories and the optional flashing archive. |

This repository does not grant permission to redistribute proprietary files. Check their terms before sharing builds. No claim of complete corresponding source is made for the external binaries.
