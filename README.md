# 上隐（topmask）

一个极简 Android 悬浮窗工具：在屏幕顶部铺一块纯色遮板，按需要在左 / 中 / 右挖出三个洞，洞区可穿透点击。免 Root、无第三方依赖、不联网。

## 用法

1. 安装 APK，授予「显示在其他应用上层」与通知权限。
2. 打开 App，点总开关开启遮板；用滑条调颜色、透明度、高度和三个洞的位置尺寸。
3. 双击遮板：显隐切换；三击遮板：关闭。点通知栏可开关遮板。
4. 预设：短按应用，长按把当前参数存入该槽位。

## 构建

```bash
cd app && bash build.sh
```

产物 `app/topmask.apk`。脚本自动识别本机 Android SDK（JDK17 + build-tools 34）或平板 Termux 的 `/root/sdk` 环境。

## 说明

包名 `io.github.changxyz_cpu.topmask`。几何变化时窗口按几何身份增量复用，避免临界位置的跳变与闪烁。
