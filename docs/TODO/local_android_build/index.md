---
repository: https://github.com/AAswordman/Operit
date: 2026-12-17
---

# macOS 本地 Android 打包与模拟器启动

初始检出没有初始化 terminal，外部依赖目录为空。本机已有 JDK 21、Android 34 ARM64 系统镜像和模拟器，但缺少 Android 36、NDK 和 CMake 3.22.1。首次 Gradle 实测选择 NDK 27.0.12077973，构建指南和 CI 中的 NDK 25.1.8937393 未在模块 Gradle 中固定。

目标是按当前源码构建 Debug APK，安装到独立的 Operit ARM64 模拟器并验证启动。此任务仅准备本机构建环境和记录实际结果，不更换应用接口或功能实现。

1. 读取构建配置与 CI，确认 SDK、外部归档和本地工具要求。
2. 初始化 terminal，获取并校验构建依赖，准备项目 Python 虚拟环境与前端 assets。
3. 使用 JDK 21 执行 `:app:assembleDebug`，记录真实失败或 APK 路径。
4. 构建成功后，核对共享端口分配与实时占用，创建独立 ARM64 AVD、安装 APK 并检查启动画面及崩溃日志。
5. 更新共享启动记录与本文件，提供可重复执行的命令和已确认的限制。

构建参考以 Gradle 和 CI 的实际配置为准：`compileSdk=36`、`targetSdk=34`、`minSdk=26`，仅 `arm64-v8a`。Debug 包名为 `com.ai.assistance.operit.debug`，共存版为 `com.ai.assistance.operit.clone`。

## 2026-12-18 进展

本机原生构建发现 MNN 的宿主机 flatc 配置继承了 Android 工具链导出的 CC/CXX，错误选择 NDK Clang / ld64.lld，无法解析 macOS 27 SDK 的 TAPI 架构。修正作用域仅为 macOS 宿主机工具：明确使用系统 Apple Clang，不改变 Android 目标编译器。修正后已通过完整 Debug 构建和模拟器冷启动验证。

## 完成记录

Debug APK 位于 app/build/outputs/apk/debug/app-debug.apk，版本 1.12.2+2，441566191 bytes。完整构建耗时 9 分 26 秒，最终同步本次生成脚本后增量打包耗时 13 秒。签名、ARM64 ABI、6 个生成脚本和 8 个 STT 模型内容核验通过。

APK 已安装至 Operit_API34，主 Activity 正常冷启动并保持前台，崩溃日志为空。应用停在首次用户协议页，协议确认、模型配置和实际 AI 对话由后续使用完成；本轮未配置模型凭据。模拟器保持运行，完整命令和端口见本机共享笔记 docs/Operit/本机启动记录.md。

构建引起的 12 个已跟踪 JS 差异已在打包后清理，最终只保留 macOS 宿主机构建修正、对应构建文档和本计划。未提交或推送。

terminal 和三份依赖归档已准备，WebChat、年度报告及 44 个工具包条目已构建，8 个 STT 模型已校验。独立模拟器 `Operit_API34` 已启动并通过 ADB 识别，使用 5554/5555 TCP，端口已登记在本机共享笔记。

首次构建因 NDK 许可证未接受而停止；已接受 SDK 许可证，安装 NDK 27、SDK 36 和 CMake 3.22.1 后继续构建。构建脚本重生成的 12 个已有 JS 文件已保存到 `.tmp/generated-before-build/` 并恢复到检出内容，避免本机构建造成无关源码变动。

[DONE]

## 2026-12-18 共存版打包

为避免与手机上已有应用冲突，使用现有 Clone 变体生成独立 application ID。Clone 资源覆盖桌面快捷方式目标包名，使快捷方式打开共存版自身。构建命令为 `./gradlew :app:assembleClone`。

本次构建约 3 分 6 秒完成。APK 位于 `app/build/outputs/apk/clone/app-clone.apk`，application ID 为 `com.ai.assistance.operit.clone`，显示名称为 `Operit Clone`，版本 `1.12.2+2` / versionCode 53，仅包含 `arm64-v8a`。文件大小 441557428 bytes，SHA-256 为 `32cfaa6a4f0db322249db68d8e9205f8090a1943e598736e0226fd6cee37d734`。APK 压缩内容完整，V2 签名验证通过，快捷方式目标包名已核对为 Clone ID。
