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

## 数据与隐私

登录时，小石榴直接向学校系统提交登录信息。你选择保存的账号信息和下载的教务数据都存放在自己的设备上。小石榴项目代码开源。

在「用电查询 → 宿舍」中可保存和切换多个宿舍。切换查询宿舍不会更改提醒订阅的房间。

在「用电提醒」中可以同时订阅多个宿舍，分别设置系统通知、邮件、低电量阈值和日报、周报、月报。订阅设置自动保存，关闭某个宿舍的两种通知即可取消订阅。

在「管理发件账号」中添加邮箱和 SMTP 授权码，验证通过后可供多个宿舍选用。QQ、163、126 和 Gmail 会自动填入服务器与端口，也可在「高级设置」中修改。其他邮箱需手动填写。

每个宿舍可选择一个发件账号，默认发给自己。可添加其他收件人或取消勾选「发给自己」。每个收件人可单独设置报告时间，未设置时跟随该宿舍的默认时间。首次开启邮件通知、切换发件账号或更改收件地址时，需先确认收件人。首次启用或切换发件账号会向所有收件人发送确认邮件，新增收件人时只向新地址发送。演示模式单独保存设置，不发送通知或邮件。

每间宿舍可以单独设置每日查询时间，默认北京时间 10:05，查询时需连接校园网。若未取得当天读数，会在设定时间过后 10 分钟、25 分钟和 1 小时补查，跨天的补查会跳过。查到低电量会立即提醒。报告默认在 10:30 发送，可自定义时间。获取当天读数后才会发送到期的报告。手机可能延迟执行后台任务，桌面端需要保持应用运行。

「用电查询」和「用电提醒」右上角「更多」中的「寒暑假更新与提醒」默认开启，对所有宿舍生效。关闭后，仅在已保存的相邻学期校历之间暂停自动查询和推送，仍可手动查询。学期内的节假日和周末照常更新。缺少相邻学期校历时也会继续更新。

邮件由本机通过 SMTP 服务器发送，使用隐式 TLS（默认端口 465）。授权码保存在本机安全存储中，删除发件账号时一并移除。删除前需先为关联宿舍切换发件账号或关闭邮件通知。

## 如何下载

安卓和电脑用户可在 [**最新版下载页**](https://github.com/pompose/Pomegranate/releases/latest) 的 **Assets（附件）** 中按文件名后缀选择安装包。iPhone 和 iPad 用户请联系开发者 [chanwingchow@163.com](mailto:chanwingchow@163.com) 获取 TestFlight 内测邀请。

| 你的设备 | 下载哪个 | 怎么安装 |
| --- | --- | --- |
| 安卓手机、平板、折叠屏（ARM64） | `.apk` | 在设备上打开文件，按提示安装 |
| iPhone、iPad（iOS / iPadOS 18.2 及以上） | [TestFlight](https://apps.apple.com/cn/app/testflight/id899247664)（邀请制内测） | 先安装 TestFlight，再点开邀请邮件中的链接安装小石榴，后续可在 TestFlight 中更新 |
| Windows 电脑（x64） | `.msi` | 双击文件，按提示安装 |
| Windows 电脑（x64，免安装） | `portable.zip` | 完整解压后，双击文件夹里的 `com.chow.pomegranate.exe` |
| Mac 电脑（M 系列芯片） | `.dmg` | 打开文件，把小石榴拖到“应用程序”文件夹 |
| Linux 电脑（x64，支持 DEB 包） | `.deb` | 用系统的软件安装工具打开 |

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
