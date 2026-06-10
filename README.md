# StatusBarNotifyCounter

LSPosed module for replacing the right-side status bar notification icons with a single solid circled number when the system status bar is configured to show only one notification icon.

## 功能

- 作用域：`com.android.systemui`
- Hook 目标：`com.android.systemui.statusbar.phone.NotificationIconContainer`
- 当 `mMaxIcons == 1` 时，把第一个通知图标替换成通知数量字符
- 隐藏其余通知图标和系统省略号/溢出点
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
