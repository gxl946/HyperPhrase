# HyperPhrase

为小米超级小爱输入法增加「输入码 → 常用语」快捷发送能力的 LSPosed 模块。

为每条常用语设置一个短输入码（例如 `cz`），在超级小爱输入法里输入这个输入码后，候选栏会直接弹出对应常用语，点选即可上屏。可直接管理小爱输入法的系统常用语及输入码。

## 功能

- 输入码快捷发送：在候选栏按输入码匹配并快捷上屏对应常用语
- 系统常用语管理：模块内直接新增、编辑、删除系统常用语（`com.miui.phrase`）及输入码
- 滑动选词：可在模块「功能」页开关
- 系统常用语界面显示输入码
- 新增 / 编辑系统常用语使用输入法进程内浮层，不收起键盘

## 适配范围

- 超级小爱输入法：`com.xiaomi.type`
- 系统常用语：`com.miui.phrase`
- LSPosed / libxposed API 102
- 开发与测试环境：Android 17 / 红米 K80 Pro

## 使用

1. 从 [Releases](https://github.com/Xposed-Modules-Repo/io.github.gxl946.hyperphrase/releases) 下载并安装 APK。
2. 在 LSPosed 中启用 **HyperPhrase**。
3. 作用域勾选「超级小爱输入法」和「系统常用语」。
4. 强制停止超级小爱输入法后重新唤起键盘。
5. 打开模块可以管理常用语和输入码。