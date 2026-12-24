# StatusBarNotifyCounter

一个 LSPosed 模块，用于在系统状态栏通知图标数量设置为 `1` 时，把状态栏时间右侧的通知图标替换为实心圆数字。

## 支持范围

仅支持 HyperOS 3。

本模块依赖 HyperOS 3 SystemUI 中的 `NotificationIconContainer`、`StatusBarIconView` 相关字段和方法。其他系统版本未适配，类名、字段名或方法签名不同可能导致模块不生效。

## 效果

![Status bar preview](assets/statusbar-preview.jpg)

## 功能

- 作用域：`com.android.systemui`
- Hook 目标：`com.android.systemui.statusbar.phone.NotificationIconContainer`
- 当 `mMaxIcons == 1` 时，把第一个通知图标替换成通知数量字符
- 隐藏其余通知图标和系统省略号/溢出点
- 状态栏可用宽度不足（例如小米超级岛展开挤压通知区域）时隐藏计数图标，避免数字被挤压发虚或缩小
- 数字使用 Unicode 实心圆数字字符显示：
  - `1-10`：`❶` 到 `❿`
  - `11-20`：`⓫` 到 `⓴`
  - 超过 `20` 时当前显示为 `⓴`


## 安装和启用

1. 安装 `app-release.apk`
2. 在 LSPosed 中启用模块
3. 作用域选择 `系统界面` / `com.android.systemui`
4. 重启 SystemUI 或重启手机
5. 在系统状态栏设置里把通知图标数量改成 `1`
