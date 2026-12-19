# HyperPhrase（小爱输入码）

为小米超级小爱输入法增加「输入码 → 常用语」快捷发送能力的 LSPosed 模块。

为每条常用语设置一个短输入码（例如 `cz`），在超级小爱输入法里输入这个输入码后，候选栏会直接弹出对应常用语，点选即可上屏。支持与系统常用语双向同步，也支持模块内常用语列表和输入码管理。

## 功能

- 输入码快捷发送：在候选栏按输入码匹配并快捷上屏对应常用语
- 常用语管理：模块内新增、编辑、删除常用语及输入码
- 系统常用语同步：读取并写回系统常用语（`com.miui.phrase`）
- 滑动选词：可在模块「功能」页开关
- 系统常用语界面显示输入码
- 新增 / 编辑系统常用语使用输入法进程内浮层，不收起键盘

## 适配范围

- 超级小爱输入法：`com.xiaomi.type`
- 系统常用语：`com.miui.phrase`
- LSPosed / libxposed API 102
- 开发与测试环境：Android 17 / 红米 K80 Pro

## 使用

1. 安装 `HyperPhrase-1.1.18.apk`（见 GitHub Releases）。
2. 在 LSPosed 中启用 **HyperPhrase**。
3. 作用域勾选「超级小爱输入法」和「系统常用语」。
4. 强制停止超级小爱输入法后重新唤起键盘。
5. 打开模块可以管理常用语和输入码。

## 构建

需要 JDK 21、Android SDK Platform 37 和 Build Tools 37.0.0。

```bash
export JAVA_HOME=/path/to/jdk21
export ANDROID_HOME=/path/to/android-sdk
./gradlew :app:assembleRelease
```

APK 输出：`app/build/outputs/apk/release/app-release.apk`。

## 说明

- 模块包名：`io.github.gxl946.hyperphrase`
- 作者：沮授大人（<https://www.coolapk.com/u/3044418>）
- 更新地址：<https://github.com/gxl946/HyperPhrase>
