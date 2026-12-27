# 小石榴 - 跨平台广财教务直连软件

[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)
[![最新版本](https://img.shields.io/github/v/release/pompose/Pomegranate?label=最新版本&color=ff7059)](https://github.com/pompose/Pomegranate/releases/latest)

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="readme/banner-dark.png" />
  <source media="(prefers-color-scheme: light)" srcset="readme/banner.png" />
  <img src="readme/banner.png" alt="小石榴 Pomegranate · 广东财经大学图书馆，亮色为广州校区日景，暗色为佛山校区夜景" width="100%" />
</picture>

> 一年好景君须记，最是橙黄橘绿时。

小石榴是一款直连学校官网的 **非官方** 广财教务客户端，由 21 级某不知名学长开发维护。小石榴想让你知道，同样的数据也可以有不同的呈现方式，他们只是不愿意把网站做好罢了。

如果喜欢小石榴，可以点亮仓库的星标 ⭐，这对小石榴很重要。

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="readme/devices-fold-dark.webp" />
    <img src="readme/devices-fold.webp" alt="iPhone Duo 模拟器实录，展开和合拢时课表在内外屏之间切换。" width="288" align="middle" />
  </picture>
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="readme/devices-flat-dark.webp" />
    <img src="readme/devices-flat.webp" alt="桌面端模块页实录，窗口由窄变宽再缩回，底部导航切换为侧栏，功能卡片随宽度重新排列。" width="348" align="middle" />
  </picture>
</p>

## 今日课表

先打开小石榴，确认本学期课表、当前教学周和校区。组件会高亮正在上的课，课间显示下一节，已结束的课会变淡。

- **Android** 长按桌面空白处，在小组件中找到小石榴的「今日课表」。拖动边缘缩短高度可切换为紧凑列表，显示开始时间、课程和教室。
- **iPhone 和 iPad** 在主屏幕添加小石榴的「今日课表」。小号显示当前或下一节课，中号显示紧凑列表，大号和超大号会根据课程数量调整行高和信息量。
- **Windows、macOS 和 Linux** 在课表右上角菜单选择「打开今日课表小窗」。拖动标题栏移动小窗，点击图钉保持置顶。关闭主窗口可以单独保留小窗。

组件跟随应用的主题色和深浅色设置。手机和平板组件最多提前准备 42 天的课表。课程列表会标注较早的同步日期。只有选课或蹭课记录、周次不明或缓存过期时，请打开应用核对。出现「时间冲突」时，请确认同一时段的全部课程和教室。

点击组件可进入今天的课表。系统省电策略可能延迟状态切换，临时调课请在应用内刷新，并以教务通知为准。

## 数据与隐私

登录时，小石榴直接向学校系统提交登录信息。你选择保存的账号信息和下载的教务数据都存放在自己的设备上。小石榴项目代码开源。

## 如何下载

安卓和电脑用户可在 [**最新版下载页**](https://github.com/pompose/Pomegranate/releases/latest) 的 **Assets（附件）** 中按文件名后缀选择安装包。iPhone 和 iPad 用户请联系开发者 [chanwingchow@163.com](mailto:chanwingchow@163.com) 获取 TestFlight 内测邀请。

| 你的设备 | 下载哪个 | 怎么安装 |
| --- | --- | --- |
| 安卓手机、平板、折叠屏（ARM64） | `.apk` | 在设备上打开文件，按提示安装 |
| iPhone、iPad（iOS / iPadOS 16.0 及以上） | [TestFlight](https://apps.apple.com/cn/app/testflight/id899247664)（邀请制内测） | 先安装 TestFlight，再点开邀请邮件中的链接安装小石榴，后续可在 TestFlight 中更新 |
| Windows 电脑（x64） | `.msi` | 双击文件，按提示安装 |
| Windows 电脑（x64，免安装） | `portable.zip` | 完整解压后，双击文件夹里的 `com.chow.pomegranate.exe` |
| Mac 电脑（M 系列芯片） | `.dmg` | 打开文件，把小石榴拖到“应用程序”文件夹 |
| Linux 电脑（x64，支持 DEB 包） | `.deb` | 用系统的软件安装工具打开 |

桌面版启动时会检查新版本。点击「下载更新」才会下载安装包，下载期间可选择「后台下载」继续使用小石榴。校验完成后，可以选「稍后」保留安装包，也可以点「重启并更新」自动覆盖安装并重新启动。系统可能要求授权。Windows 免安装版会继续使用 ZIP。若更新失败，可打开安装包手动安装。

## 致谢

谢谢每一位给小石榴提建议、反馈问题的财宝，特别感谢以下几位：

- **格拉多松** 帮助小石榴重制版恢复正常运行。
- **cd233ljx** 开源的 [gdufe-campus-balance](https://github.com/cd233ljx/gdufe-campus-balance) 为宿舍水电查询功能提供了参考。
- **suelingquan（斋藤酱）** 的反馈和开源项目 [gdufe-transfer-assistant](https://github.com/suelingquan/gdufe-transfer-assistant)，帮助小石榴添加了很多好用的功能。

## 许可证

本项目采用 MIT 许可证，详见 [LICENSE](LICENSE)。

This project is licensed under the MIT License - see the [LICENSE](LICENSE) file for details.

你可以自由使用、修改、分发本项目（含商业用途），只需保留版权声明与许可证原文。
第三方依赖各自遵循其原有协议，例如验证码识别用到的 Tesseract 训练数据为 Apache-2.0。
