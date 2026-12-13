# Sonora Android (MVP)

Sonora 风格的安卓音乐客户端 MVP：深色界面、全屏歌词、播放队列。
界面风格参考桌面端 Sonora（https://github.com/sonorahq/sonora），未使用其美术素材。

## 功能
- 本地音乐扫描播放（MediaStore）
- 播放队列、专辑页、艺人页、搜索
- 歌词显示（同名 .lrc 文件，同步高亮）
- 深色主题、专辑封面
- 后台播放 + 通知栏控制（Media3 MediaSessionService）
- 流媒体源暂未接入，接口预留在 PlaybackService

## 技术
Kotlin + Jetpack Compose + Media3 (ExoPlayer)

## 构建
GitHub Actions 自动编译，APK 见 Releases。本地：`gradle assembleDebug`
