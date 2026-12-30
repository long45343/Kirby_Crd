# R14.1 source map

1. [Pinned manifest](source/manifest-pinned.xml) fixes 1,185 Git revisions. [sources.tsv](sources.tsv) lists their checkout paths, fetch URLs and commit IDs. The original relative GitHub remote is expanded for a local manifest.
2. [Project index](PROJECTS.md) links the 42 patched checkouts and the kernel support repository. [Additional files](source/patches/untracked/) are installed by [apply.sh](source/apply.sh). Nested patch files are inputs to their parent projects.
3. [inputs.txt](inputs.txt) lists the 59 paths imported locally from the published archive. [File digests](source/SHA256SUMS.txt) cover the assembled bundle except the digest file itself. The original [bundle notes](source/README.md) refer to the packaged skill. Use [BUILD.md](BUILD.md) for the standalone scripts.
4. The [Android common kernel](https://android.googlesource.com/kernel/common/+/d03cb1d7abcd078dabe73ed711be068ca9b364b8) lives at `kernel/google/android14-6.1-2024-11_r1`. See `arch/arm64/configs/gki_defconfig`, the [device patch](source/patches/device-lenovo-kirby.patch) and `device/lenovo/kirby/kernel/source_gki_tb321fu.config` in the prepared tree.
5. [Third-party notes](THIRD_PARTY_NOTICES.md) identify external binaries and limits on source verification. Pinning a commit does not guarantee continued public access to its remote.

The release checks cover the bundle and local build inputs. A clean network sync, complete recompilation and byte-for-byte reproduction of the published images have not been verified here.
