# 校园 VPN

模块页的「校园 VPN」使用 OpenConnect 的 Array 协议，Android、iOS 和桌面端共用界面及账号管理。系统 VPN 与小石榴的 WebVPN 登录和 Cookie 相互独立。当前支持门户账号密码和 IPv4 隧道，不处理额外认证挑战。

[广财教务处指南](https://jwc.gdufe.edu.cn/2024/1227/c4130a215045/page.htm)给出的入口是 `https://vpn.gdufe.edu.cn`。站点显示名为 `GDUFE`，使用 HTTPS 默认端口 443。客户端验证网关证书，证书异常时不会继续登录。

2026 年 12 月 29 日实测网关只发送了站点证书。Android 上仅当该域名验证失败且 OpenSSL 报告找不到本地签发者时，客户端才使用 [DigiCert 中间证书](https://cacerts.digicert.com/DigiCertBasicOVG2TLSCNRSA4096SHA2562022CA1.crt) 补链，重新校验服务器用途、域名、有效期及到 Android 可信根的完整路径。OpenConnect 9.21 启用了 `PARTIAL_CHAIN`，因此中间证书仅作为候选签发者传入，不加入 CA 信任库。若学校更换签发机构且仍缺少中间证书，须重新核对网关证书的 CA Issuers 和新证书的 SHA-256。

## 站点与账号

在新增或编辑账号的底部弹窗展开「站点设置」，可编辑名称、服务器域名或 IPv4 地址和端口，也可以重置广财默认值。连接固定使用 HTTPS 和 Array 协议。更换学号、服务器或端口时，如果有密码，会同时清空密码并关闭记住密码。未输入密码时可以预先打开记住密码。保存只修改当前账号，取消不影响原配置。

顶部卡片显示选中账号的站点，账号列表独立滚动。右侧开关用于连接和停止。连接中可取消，停止过程中再次点击可排队重连。切换账号时先停止旧隧道，再使用选中的账号发起连接。添加或编辑其他账号不会打断当前连接，修改使用中账号的凭据、地址或分流规则后需要重新连接。当前教务账号在学校默认站点下自动显示。点铅笔编辑账号，删除需二次确认。新增、编辑和连接时补输密码使用 Navigation 3 底部弹窗，导航参数中不保存密码。账号按服务器、端口和用户名区分，保存在各平台的 SecureStore 中。只有主动勾选记住密码并保存时才持久化密码。连接失败后可在当前页直接重试。

新增和编辑时，仅提示学号以输入内容开头的本机教务账号。输入为空时列出全部教务账号。仅登录第二课堂的账号不参与提示。添加时点选已保存的同站点 VPN 账号会直接选中该账号。账号提示只用于选择学号。仅在连接 `vpn.gdufe.edu.cn:443` 且学号与当前教务账号相符时，密码留空可复用当前教务密码。不会自动将该密码写入 VPN 账号，手动输入优先。

### 教务直连失败时

登录页默认选中「自动」，按直连、校园 VPN、WebVPN 的顺序尝试可用方式。「校园 VPN 连接策略」默认为「仅手动连接」，此时跳过按需连接。选择「需要时询问」后，前台教务会话的只读请求遇到网络错误时通过全局 Snackbar 询问。关闭或忽略后，同一账号和网络下不会反复询问。Android 和桌面端还支持「自动连接」。认证失败、证书错误、选退课提交都不会触发系统 VPN 自动重试。

按需连接只使用当前教务账号和学校默认服务器。Android 仅在网络已验证、未发现其他 VPN 且已获得系统 VPN 授权时自动连接。发现其他 VPN 或无法确定 VPN 状态时需要用户操作并确认。桌面端检查活动网卡、隧道特征和本地客户端及脚本，在发现其他隧道或无法判断时不会自动连接。iOS 连接前会要求确认。连接成功后最多重试一次原查询。

### 连接记录

「设置 → 高级 → VPN 连接记录（调试）」默认关闭，同时隐藏校园 VPN 页的记录入口。开启后，Android、iOS 和桌面内置客户端在隧道读写处按远端 IPv4、协议和端口汇总最近 96 个目标，统计上下行字节和最后活动时间。只统计有出站流量的目标。只给实际产生流量的地址加标签，标签来自本次分流规则的域名解析结果。多个名称共用地址时显示匹配数量，不据此断定访问了其中某个网站。不记录报文内容或将记录写入磁盘。查看记录时才向界面传递快照。关闭调试或断开连接时清空，不影响网速统计。桌面版回退到系统安装的 OpenConnect 时不提供连接记录。

### 分流规则

每个账号都有独立的 IPv4 允许列表，在账号编辑页展开「分流规则」可以修改或重置。默认列出教务、统一认证、图书馆等广财服务。每行输入一个完整域名、IPv4 地址或 CIDR，最多 128 条。不支持通配符、URL 或默认路由。域名在连接前通过当前网络解析，路由按目标 IP 匹配，使用同一 IP 的其他域名也会经过 VPN。没有解析结果的域名会被略过，解析地址变化后需重新连接。可以为仅校内可解析的主机手工填写地址或网段。没有有效目标或去重后超过 256 个目标时停止连接。

Android 和 iOS 使用系统分流路由，保留原网络 DNS 和网关排除项。桌面端在 OpenConnect 调用系统 vpnc-script 时设置允许列表，不指定全局 DNS。其他 IPv4 地址与 IPv6 使用原网络。

### 演示模式

打开全局演示模式后，校园 VPN 使用同一套页面、账号弹窗和站点编辑器。首次打开时会用当前演示学号及另一个预设学号展示账号列表。演示模式下新增的账号也能免密连接、取消、断开或切换。演示连接不会向网关发送请求、申请系统权限、启动 VPN 服务或更改系统路由。账号、站点和模拟连接只在演示期间保存在内存中，与实际 VPN 连接和安全存储隔离。

## Android

支持 Android 11 及以上 ARM64 设备，内置 OpenConnect 9.21。Android 13 及以上首次连接会请求通知权限。拒绝后仍可以连接，点击页面右上角的通知图标可调整设置。通知显示站点、状态、连接时长和上下行速率，支持取消、暂停和断开。系统允许单独划掉通知时，服务会在连接仍有效且通知权限可用时静默恢复同一条通知，保持计时。暂停或断开后移除通知。

Android 亮屏时每秒通过 OpenConnect 命令管道请求一次虚拟网卡累计字节数。界面和通知显示按实际时间差计算的上下行速率，不发测速请求。息屏停止采样，亮屏后重新取基线。演示模式使用示例数值。

### 网络行为

授权后占用当前 Android 用户的系统 VPN，所有应用共享。使用网关提供的 IPv4 地址和账号的分流规则。通知栏和模块页均可断开，进程重启后不会自动重连。小石榴的「连接方式」可选「直连」，连接 VPN 不会自动修改该设置。

### 构建和替换原生库

Android 构建时仅在本地构建目录中修改 OpenConnect 9.21 的协议注册表和默认协议，保留 Array 回调，让链接器移除其他协议的实现。OpenSSL 使用完整 LTO，保留错误文本和证书校验。其他依赖使用 ThinLTO。升级 OpenConnect 时要同步核对协议表结构。仅 Android 裁剪协议注册表。三端均由 common.sh 锁定 OpenConnect 版本和源码校验值，应用同一份 Array 补丁。

`array-framing.patch` 修复了网关分段下发配置时的读取失败。先读满 16 字节响应头，再按偏移 12 处的小端长度读取正文，每条配置最多 1 MiB。连接后继续支持 OpenConnect 9.10 起的 TLS 合包和拆包修复，处理合包时只在末尾移动一次剩余数据。三端默认使用 TLS，不主动请求 UDP 加速通道。升级时应验证跨 TLS 记录的响应头和正文、超过 16 KiB 的配置、截断和超限响应。原生层通过 `tunnel-result.h` 的错误码区分网关拒绝、会话失效、配置收发或解析失败和缺少 IPv4 地址等情况。修改错误码时需同步更新 `VpnState.kt` 和 `CampusPacketTunnel.m`，界面只显示本地化提示。

macOS 或 Linux 需要 Android NDK 28.2.13676358、Bash、Perl、Make、curl、shasum、patch 和 tar。执行 `./gradlew :androidApp:assembleDebug -Parm64Only=true` 时会运行 `buildCampusVpn`，首次构建从上游下载并校验源码和公开中间证书。可提前将构建脚本列出的三个归档和 DER 格式的 `.crt` 文件放入 `build/campusvpn/`。按构建脚本、补丁和错误码头文件的组合哈希值缓存解压和编译结果。

- [OpenConnect 9.21 源码](https://www.infradead.org/openconnect/download/openconnect-9.21.tar.gz) 使用 LGPL 2.1，包含 json-parser。
- [OpenSSL 3.5.10 源码](https://github.com/openssl/openssl/releases/download/openssl-3.5.10/openssl-3.5.10.tar.gz) 使用 Apache 2.0。
- [libxml2 2.14.6 源码](https://download.gnome.org/sources/libxml2/2.14/libxml2-2.14.6.tar.xz) 使用 MIT 许可证。

许可证随 APK 放在 `assets/licenses/`。可在解压目录修改并重建 OpenConnect，替换 `.libs/libopenconnect.a` 后运行 `./gradlew :androidApp:buildCampusVpn --rerun-tasks`，再打包 APK。JNI 胶水代码在 `tunnel.c`。

## iOS

主应用使用 `NETunnelProviderManager`，独立的 `CampusTunnel.appex` 通过 [NEPacketTunnelProvider](https://developer.apple.com/documentation/networkextension/nepackettunnelprovider) 读写系统 IP 包。OpenConnect 处理 Array 登录和隧道。扩展将网关下发的 IPv4 地址、包含和排除网段、DNS 设置交给系统。使用 Apple 的 SecTrust 校验证书和服务器名称。默认学校域名缺少中间证书时，附加公开的候选证书，信任锚仍由系统提供。

- 用 Xcode 打开 `iosApp/module.xcodeproj` 并构建 `iosApp`。真机签名时，主应用和 `com.chow.pomegranate.CampusTunnel` 的 App ID 和描述文件都要支持 Network Extensions 的 Packet Tunnel 和现有 App Group `group.com.chow.pomegranate`。小组件继续使用自己的权限文件。
- 首次在应用内点击连接时批准系统 VPN 配置。扩展只在启动时接收账号密码。系统配置和共享偏好不保存密码。可以从系统设置断开，再次连接请回应用操作。系统显示 VPN 标识。
- `prepare-ios.sh` 从校验过的 OpenConnect 9.21 与 OpenSSL 3.6.5 源码构建 arm64 真机和模拟器静态库。离线可将 `openconnect-9.21.tar.gz` 和 `openssl-3.6.5.tar.gz` 放入 `build/campusvpn/`。扩展使用现有套接字，不启动外部脚本或浏览器。许可位于 `CampusTunnel.appex/Licenses`。
- 仅在 VPN 卡片可见时按秒向扩展请求收发字节总量，再按单调时钟的时间差计算速率。
- 模拟器可以检查界面、编译和协议实现。系统授权、其他应用的网络流量、锁屏和 Wi-Fi 与蜂窝网络切换须用签名真机验证。

### TestFlight 内部测试

在 Xcode 登录项目所属团队，确认 `iosApp/Configuration/Config.xcconfig` 中的团队、版本和构建号。团队未登记测试设备时，可在仓库根目录执行 `bash build-plugins/campus-vpn/build-ios-internal.sh`。脚本先归档，再让 Xcode 自动更新描述文件并进行分发签名。导出后会检查主应用、隧道和小组件的签名及共享组，并检查主应用和隧道的 Packet Tunnel 权限。

脚本仅在本地导出内部测试专用的 IPA，完成后打印文件路径。它不会上传或送审。对外测试或上架需另行构建。

## 桌面端

GitHub 发布的 macOS 版本使用系统扩展。Windows、Linux 和未嵌入系统扩展的 macOS 构建优先使用应用目录下的 `campus-vpn/openconnect` 或 `openconnect.exe`。只有未随附客户端时才查找系统安装。正式包随附固定版本的 vpnc-script。使用系统客户端时仍需安装对应脚本。各平台需要具备创建隧道和配置路由的权限。小石榴不自动提权。内置客户端按秒向应用报告上下行累计字节数，不发送测速请求。

- macOS 本机开发签名可在 `:desktopApp:createReleaseDistributable` 后运行 `build-plugins/campus-vpn/build-macos-development.sh`。Xcode 使用 iOS 工程里的开发团队，为主应用和 `com.chow.pomegranate.MacCampusTunnel` 分别申请 Mac 开发描述文件，产物写入 `build/campusvpn/macos-development/products/Debug/`。需要在 Xcode 登录并注册测试 Mac。将开发包放在“应用程序”目录，首次手动连接时批准网络扩展和 VPN 配置。此包通过系统扩展复用 iOS 的 Packet Tunnel。开发描述文件仅适用于已注册的测试 Mac。
- GitHub 标签发布只生成一个 macOS DMG。主构建和备用构建共用 `macos-release` 环境，按顺序嵌入扩展、签名 JAR 中的原生库、重建 AOT 缓存、签名应用与 DMG、运行验证、提交 Apple 公证并装订公证票据。任一步失败都不会上传未通过检查的安装包。
- 更换证书时同步更新环境中的 `MACOS_CERTIFICATE_BASE64`（加密 P12）、`MACOS_CERTIFICATE_PASSWORD`、`MACOS_HOST_PROFILE_BASE64` 和 `MACOS_TUNNEL_PROFILE_BASE64`。两个 Developer ID 分发描述文件都需要包含新证书及 `packet-tunnel-provider-systemextension` 权限，主应用另需系统扩展安装权限。
- 公证凭证使用 `MACOS_NOTARY_KEY_BASE64`（P8）和 `MACOS_NOTARY_KEY_ID`，团队密钥另需 `MACOS_NOTARY_ISSUER_ID`。请将凭证保存在发布环境的 Secrets 中。
- macOS 和 Linux 打包时由 `:desktopApp:buildDesktopVpn` 调用 `build-desktop.sh`。Linux 需安装 pkg-config、libxml2、OpenSSL、zlib 的开发包，macOS 使用 Xcode SDK 和校验过的 OpenSSL 源码。
- Windows x64 与 OCR 一样在 MinGW 构建机上执行 `bash build-plugins/campus-vpn/build-desktop.sh Windows`，将整个 `build/campusvpn/client-Windows/` 复制到 Windows 打包机相同目录，包含 OpenConnect、Wintun、vpnc-script-win.js 和许可证。
- 打包后执行 `.github/scripts/verify_desktop_runtime.py` 检查客户端路径、版本和 Array 支持。

命令行客户端通过标准输入接收密码。macOS 系统扩展与 iOS 共用隧道实现，通过本次启动参数接收密码。仅在学校默认地址使用额外的中间证书，使用前先通过 JVM 信任库验证它的签发路径。客户端退出时清理临时证书。界面退出进程时会请求客户端断开。

## 真机验收

1. 在校外打开模块页，检查站点和账号，选用当前教务账号或输入融合门户密码，确认系统 VPN 授权。
2. 等待界面显示已连接，用浏览器和小石榴分别访问教务系统。检查日常互联网访问和校园域名解析。
3. 测试从模块页、Android 通知和 iOS 系统设置断开。确认系统 VPN 标识消失，外网可用。
4. 若网关要求额外验证，请改用学校官方客户端。报告问题时不要附带密码、Cookie 或含个人信息的认证日志。
