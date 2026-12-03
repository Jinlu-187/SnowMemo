# SnowMemo · 发牌便签 v1.0

一个「写完一甩就挂起来」的安卓便签小应用。

便签像发牌一样朝任意方向（左 / 右 / 上 / 下）甩出去，就会「啪」地挂到页面顶部的挂栏上；
挂栏只在打开本 App 时出现，退出就收起（不是系统悬浮窗）。

## 功能

- **顶部挂栏**：便签挂在本 App 界面顶部的栏杆上，一排排叠着，像桌面挂图钉便签。
- **发牌手势**：便签纸上写文字、加表情，写完后朝任意方向快速一甩（fling），便签就会带着动画飞出去，挂到顶部挂栏。
- **一轮 66 张**：每轮最多叠 66 张便签。挂满时会弹出对话框询问是否开启「新的一轮」——确认后旧的一轮整体取下，新一轮从空挂栏开始。
- **便签纸样式**：6 种便签纸底色（浅黄 / 粉 / 薄荷绿 / 淡紫 / 橙 / 天蓝），带一点纸的质感。
- **本地保存**：便签内容与当前轮次用 SharedPreferences 持久化，关掉 App 再打开还在。

## 安装

1. 打开 [Releases](https://github.com/Jinlu-187/SnowMemo/releases) 页面。
2. 下载最新 Release `v1.0` 里的 `SnowMemo-v1.0.apk`。
3. 传到手机上点击安装（首次需允许「安装未知来源应用」）。

系统要求：Android 5.0（API 21）及以上。

## 使用

1. 打开 App，底部是便签纸输入区，点一下就能写文字、加表情。
2. 写完，手指在便签纸上朝任意方向快速一甩。
3. 便签飞出去，挂到顶部挂栏上；计数器 `n/66` 加一。
4. 挂满 66 张会弹窗问是否开启新一轮；选「开启新一轮」，旧的一轮整体取下。

## 构建

仓库自带 GitHub Actions 工作流，推送到 `main` 就会自动打包并发布 Release。

本地构建（不依赖 Gradle，直接 aapt2 + javac + d8 + apksigner）：

```bash
export JAVA_HOME=/path/to/jdk17
export ANDROID_HOME=/path/to/android-sdk   # 需含 build-tools 34 与 platforms/android-34
./build_apk.sh
```

产物：`SnowMemo-v1.0.apk`（使用仓库内 `keystore.b64` 还原的固定密钥签名）。

## 项目结构

```
app/src/main/
  AndroidManifest.xml
  java/com/jinlu/snowmemo/SnowMemo.java   # 单 Activity，纯代码 UI
  res/values/strings.xml
  res/values/styles.xml
  res/drawable/ic_launcher.xml
build_apk.sh                              # aapt2 + javac + d8 + zipalign + apksigner
keystore.b64                              # 签名密钥库（base64）
.github/workflows/build-apk.yml           # 自动构建 + 发布 Release
```

## 说明

- 包名 `com.jinlu.snowmemo`，`versionCode 1`，`versionName 1.0`。
- 版本 1.0 为初版效果版：挂栏、发牌手势、66 张一轮、新一轮弹窗均已实现。
