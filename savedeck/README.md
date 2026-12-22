# SaveDeck · ARMSX3 1.8.2 for Android ARM64

这个分支从 [ARMSX2/ARMSX3 的 1.8.2 提交](https://github.com/ARMSX2/ARMSX3/tree/6e2d86b9efcfe60fbea345ced7c42441883f01c8) 分出。ARMSX3 基于 RPCS3，版权归 RPCS3、ARMSX3 及其他贡献者所有。核心适用 [GPL-2.0-only](../LICENSE)，个别文件、依赖和资源另有许可。上游提供了[通用第三方声明](../android/armsx3-ui/app/src/main/assets/licenses/open_source_licenses.json)及 [GitHub 版补充声明](../android/armsx3-ui/app/src/github/assets/licenses/open_source_licenses_github.json)。

## 取得源码与构建

```sh
git clone --branch codex/savedeck-1.8.2 --recurse-submodules https://github.com/dvai/ARMSX3.git
cd ARMSX3
git clone https://github.com/SnowflakePowered/librashader 3rdparty/librashader
git clone https://github.com/bylaws/libadrenotools android/armsx3-ui/app/src/main/cpp/libadrenotools
```

按[上游构建说明](../README.md)准备 Android SDK、CMake、JDK 17 和第三方依赖。此版本选用 Android 11、ARMv8.1 的 legacy 变体，使用 NDK 29，按[发行脚本](../android/build-variants.sh)设置本地路径并运行 `android/build-variants.sh legacy`。GitHub 自动生成的源码 ZIP 不包含子模块内容，建议用上面的 Git 命令获取源码。

SaveDeck 使用[官方 1.8.2 发行版](https://github.com/ARMSX2/ARMSX3/releases/tag/1.8.2) 的 `ARMSX3-1.8.2-legacy-armv8.1-sdk30.apk`。提取的两个原生库与界面图标均保持原样，库文件 SHA-256 如下。

| 文件 | SHA-256 |
| --- | --- |
| libarmsx3-core.so | `763b9fc417776b7eef390d1d602d5a8b519bfdb0915f5119b8b79484beac786c` |
| libarmsx3-jni.so | `4f30cf44e70e9521ec38f625923d06376090778b67edf4a133f7f62c6a04460b` |

## SaveDeck 接入改动

2026-12-22 增加 [JNI 声明和回调](app/src/main/java/com/armsx3/core)与[独立 Android 播放器](app/src/main/java/com/savedeck/app/player)。接入代码管理核心下载校验、固件安装、Vulkan 表面、手柄输入、存档标题识别和 `Video@@Resolution Scale` 分辨率设置。用户自行提供 PS3 固件和游戏。

[prepare.py](tools/armsx3/prepare.py) 用于从上述官方 APK 提取和校验配套的两个原生库与图标。在本目录下可运行 `python3 tools/armsx3/prepare.py /path/to/ARMSX3-1.8.2-legacy-armv8.1-sdk30.apk`。

[host.patch](host.patch) 记录 SaveDeck 宿主现有文件的接入改动，包含两个核心共用的注册和启动逻辑。补丁针对 SaveDeck 宿主，不能应用到上游模拟器源码。这里的接入文件依赖 [SaveDeck 播放器](https://github.com/dvai/SaveDeck-Simulator) 及应用环境，单独编译上游核心时无需这些文件。SaveDeck 自有接入代码按 [MIT](LICENSE) 提供，上游的许可和版权声明继续适用。软件不提供任何担保。
