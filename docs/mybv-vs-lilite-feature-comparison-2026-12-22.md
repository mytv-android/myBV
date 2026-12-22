# myBV 与 LiLite 功能对比报告

- 对比日期：2026-12-22
- myBV 基线：`aa7539d27890752c01a534b8ec1d4cda1bde0cc9`（`main`，2026-12-22）
- LiLite 基线：`9005fe3f3a4b31b0af5f805dd6088da566135416`（`main`，2026-12-20）
- 对比方式：源码与 README 静态核对；未构建、未安装、未做真机性能或账号权限实测

> **范围说明**：LiLite 当前仓库是 iOS / iPadOS 客户端，Mac 版另有独立仓库，不在本次对比范围内。因此本报告比较的是“同一内容生态下的功能覆盖与产品取向”，不是同一平台上的直接优劣排名。

## 1. 结论摘要

1. **平台定位明显错位。** myBV 面向 Android 手机、平板、折叠屏和 Android TV；LiLite 面向 iPhone 和 iPad，最低 iOS 17，Mac 版独立发布。两者不是同一设备上的直接替代品。
2. **myBV 的优势在电视与 Android 播放链路。** Leanback 启动、方向键焦点、电视返回逻辑、折叠/双屏适配、6 个 AppWidget、HDR Vivid / 8K / Dolby Vision、HTTP 与 gRPC 双通道、三种渲染面和应用内更新，都有明确源码支撑。
3. **LiLite 的优势在 iOS 原生体验与完整的个人库。** mpv / AVPlayer 双内核、系统 PiP、DLNA / AirPlay、离线下载与离线播放、多账号角色路由、WebDAV / 加密数据包备份、评论与弹幕写入、私信和动态发布，覆盖比 myBV 更完整。
4. **两者共同覆盖了 B 站客户端的核心闭环。** 普通视频、番剧影视、直播、搜索、历史、稍后再看、收藏追番、登录、弹幕、字幕、SponsorBlock、互动视频等均有实现；差距主要在“社区写入”“离线库”“投屏”“数据迁移”和“TV 交互”。
5. **LiLite 的插件、完整主题商店和部分画面增强不能按已实现功能计入。** 最新公开源码快照的 Manifest 仍是 `1.0.26 (43)`，插件文档却描述了完整 JavaScript 插件系统，主题文档称商店从 `1.0.70` 起提供；公开源码中没有找到对应运行时。README 也明确说明公开源码与 TestFlight 进度可能不同。

## 2. 对比口径与证据等级

本报告使用以下标记：

- **确认**：能在源码中找到对应实现，或由源码中的明确入口、数据流和设置项共同确认。
- **文档宣称**：README / 发布说明有描述，但未在源码中完成核对。
- **未找到**：在本次检查范围内没有找到对应实现；不等同于断言项目绝对不支持。
- **不适用**：由平台或产品形态决定，不作为功能缺口。

“接口偏好”“播放源”“内容源”“插件”分开表述：myBV 的 HTTP / App / gRPC 选择属于接口通道，不自动等同于可安装插件或第三方内容订阅源。

## 3. 项目定位总览

| 维度 | myBV | LiLite | 差异说明 |
| --- | --- | --- | --- |
| 定位 | Android 移动端与 Android TV 的 B 站客户端（M1） | iPhone / iPad 的 B 站第三方客户端（L1） | 一个偏“全形态 Android + TV”，一个偏“iOS 原生体验” |
| 平台 | Android 6.0+（`minSdk 23`），`targetSdk 37`（M3） | iOS / iPadOS 17+（L1、L2） | 平台不重叠 |
| 设备形态 | 手机、平板、电视、折叠屏、双面屏；可强制手机/平板/TV 布局（M1、M5） | iPhone、iPad；侧边栏、分栏设置与外接键盘快捷键（L2、L10） | myBV 更强调 Android 多形态与远距交互 |
| 技术栈 | Kotlin、Jetpack Compose / Material3、Media3 / ExoPlayer、Ktor、gRPC / Protobuf、Room、DataStore（M3、M6） | SwiftUI / UIKit、Xcode / Swift Package、mpv / libmpv、AVPlayer、FFmpeg、libass（L2、L3） | 播放内核与系统集成方式不同 |
| 当前版本 | 按源码公式推导为 `1.1.0.r1253.aa7539d2`，构建类型追加后缀；未实际构建（M3） | Manifest 为 `1.0.26 (43)`（L2） | LiLite 文档中的 `1.0.70` 与当前 Manifest 不一致 |
| 分发与更新 | GitHub Releases；应用内检查、后台下载、PackageInstaller 安装，失败时回退系统安装器（M1、M14） | 主要通过 TestFlight；应用内检查 GitHub Releases 并提示，安装跳外部渠道（L1、L13） | myBV 的更新闭环更完整 |

## 4. 功能差异矩阵

| 功能领域 | myBV | LiLite | 对比结论 |
| --- | --- | --- | --- |
| 普通视频 | 确认：推荐、热门、分区、详情、选集、相关推荐、历史续播（M4、M17） | 确认：推荐、热门、视频详情、分 P / 合集、续播（L9、L10） | 核心能力均具备 |
| 影视 / 番剧 | 确认：番剧、国创、电影、纪录片、电视剧、综艺；PGC 索引与时间表（M18） | 确认：番剧、影视、订阅、更新日历、收藏分类（L9、L10） | 覆盖接近；LiLite 的收藏分类更细 |
| 直播 | 确认：推荐、关注、两级分区、房间信息、多线路与 FLV/fMP4/TS/HLS 选择（M18） | 确认：分区、关注、直播间搜索、赛事入口、弹幕与 SC（L9、L10） | 均完整；LiLite 的直播互动入口更丰富 |
| Shorts / 竖屏 | 确认：独立“刷刷”入口与播放器池，纯净模式可隐藏（M4） | 未找到独立 Shorts / 刷刷产品入口 | myBV 在多这一层内容形态上更明确 |
| 漫画 | 未找到原生漫画阅读器；只有 UGC 漫画分区与“漫画改”筛选 | 确认：创作者漫画列表，详情跳转 B 站漫画网页；不是原生阅读器（L9） | 两者都不是完整漫画产品，LiLite 多一个网页入口 |
| 首页与导航 | 确认：固定四个一级入口“首页 / 刷刷 / 动态 / 我的”，首页五标签；手机底栏、平板/TV 导航轨（M4、M5） | 确认：默认“首页 / 动态 / 我的”，首页六频道；主栏目与频道可增删排序，支持 iPad 侧边栏（L10） | LiLite 导航更可配置；myBV 更适合电视 |
| 热门、分类与索引 | 确认：31 个 UGC 主分区、PGC 六类与索引筛选（M17、M18） | 确认：热门、排行/分区、番剧影视分类与搜索筛选（L9、L10） | 覆盖接近 |
| 搜索 | 确认：综合、视频、番剧、影视、UP 主；热搜、联想、历史、排序/筛选；直播搜索尚未接入（M17） | 确认：综合、番剧、影视、直播间、用户、专栏；搜索历史导入导出/清空（L9、L10） | LiLite 搜索域更广，myBV 缺直播搜索 |
| 动态与关注 | 确认：动态浏览与关注状态；动态底部转发/评论/点赞仅显示统计，未找到写入实现（M10） | 确认：动态浏览、发布、转发、定时发布、筛选（L10、L16） | LiLite 的社区写入明显更完整 |
| UP 主空间 | 确认：空间、投稿、直播卡、关注/取关（M19） | 确认：创作者空间、漫画、大航海成员、投稿与直播入口（L9） | LiLite 的空间内容组织更丰富 |
| 播放内核 | 确认：当前实际只创建 Media3 / ExoPlayer；仓库中的 VLC 等模块不等于可切换内核（M6） | 确认：mpv 与 AVPlayer 双内核，默认 mpv，可切换（L3） | LiLite 在内核选择上更强 |
| 清晰度与 HDR | 确认：240P–8K、HDR、Dolby Vision、HDR Vivid；AVC/HEVC/AV1/DVH1/HVC1；HDR Vivid 依赖 App gRPC（M6、M7） | 确认：多画质、H.264/HEVC/AV1/杜比优先、VideoToolbox 策略；mpv 的 HDR/DV 元数据直通尚未实现，需要系统 HDR 输出时切 AVPlayer（L3、L4） | myBV 的 Android HDR/Vivid 通道更明确；LiLite 的解码策略更灵活 |
| 倍速、画幅与音轨 | 确认：0.5×–3×、跳过静音、缓冲档、画面比例/缩放、音频平衡（M6、M7） | 确认：0.5×–3× 可自定义、长按加速、亮度/音量/进度手势、音质与音画同步（L4、L11） | 基础能力持平，LiLite 的手势与音画设置更细 |
| 弹幕 | 确认：XML/gRPC 分段、蒙版、类型、密度、等级过滤、透明度、显示区域；发送弹幕明确不支持（M7、M10） | 确认：实时弹幕、特殊弹幕、样式与正则/云端过滤、发送/撤回/举报/屏蔽/点赞（L5、L16） | LiLite 更强，尤其写入与治理 |
| 字幕 | 确认：Web/App 在线字幕、BCC、CC/AI 轨道、字号/背景/边距设置（M7） | 确认：在线字幕、第二字幕、本地 JSON/BCC/VTT/SRT/ASS、libass 渲染、样式与导出（L5） | LiLite 的字幕工作流更完整 |
| 后台播放、PiP 与小窗 | 确认：前台媒体服务、MediaSession、锁屏/通知控制；Android PiP，与后台听互斥（M8） | 确认：后台音频、锁屏/控制中心、手动/自动 PiP；mpv 使用 sample-buffer PiP（L3、L11） | 两者都有；LiLite 的 PiP 与后台组合更灵活 |
| 投屏 / AirPlay | 未找到 DLNA、Cast、AirPlay、Miracast 等通用投屏实现；只有系统 PiP | 确认：DLNA 设备发现与播放控制；AVPlayer 路径另有 AirPlay（L3） | LiLite 明显更强 |
| 离线下载 / 缓存 | 确认：系统 DownloadManager 下载；DASH 音视频会生成两个文件且不自动合并，未找到应用内离线库（M9） | 确认：离线队列、分集/分 P、后台下载、断点续传、离线播放与缓存列表（L6） | LiLite 的离线体验明显更完整 |
| 历史记录 | 确认：Web/App 云端历史、UGC/PGC、进度、分页、单删与清空（M19） | 确认：云端历史、搜索、暂停/恢复记录、批量删除、清空、续播（L8） | LiLite 的历史管理更细 |
| 稍后再看 | 确认：读取、添加、删除、清空、进度，可同步到 TV 桌面频道（M19） | 确认：云端稍后再看与收藏体系（L8） | myBV 多 TV 桌面入口 |
| 收藏与追番 | 确认：收藏夹读写、追番/追剧；当前收藏内容只保留视频类型（M19） | 确认：视频、追番、追剧、专栏、笔记、话题、课堂等收藏分类（L8） | LiLite 的收藏覆盖更广 |
| 云端同步 | 确认：历史、收藏、追番、稍后再看依赖 B 站账号云端数据（M19） | 确认：观看、收藏、订阅等随账号同步，并可为不同角色分配账号（L7、L8） | 基础同步持平，LiLite 的角色路由更灵活 |
| 登录与匿名使用 | 确认：Web 二维码、App 扫码、短信登录；无痕主要抑制心跳/历史上报（M11） | 确认：密码、短信、扫码、Cookie、网页登录；推荐/取流/心跳等角色可用游客（L7） | LiLite 登录方式与匿名角色更多 |
| 多账号与数据迁移 | 确认：Room 多账号添加/切换/删除/续期；未找到 WebDAV 或设置数据包备份（M11） | 确认：钥匙串多账号、角色路由、WebDAV、加密数据包导入导出（L7） | LiLite 明显更完整 |
| 评论与互动 | 确认：评论/楼中楼读取、图片预览、点赞投币收藏关注；未找到评论发布/回复/点赞，动态写入也未实现（M10、M19） | 确认：评论发布/回复/点赞/删除、图片评论、弹幕发送、动态发布、私信（L16） | LiLite 的社区互动覆盖明显更广 |
| TV 遥控器体验 | 确认：Leanback 启动、TV 导航轨、方向键焦点、返回键分层、评论/图片预览遥控处理（M2、M5） | 不适用：无 tvOS / Android TV 版本；iPad 外接键盘快捷键不等于电视遥控器（L2、L11） | myBV 独占优势 |
| 折叠屏 / 平板适配 | 确认：手机/平板/TV/折叠分屏自适应，折叠状态保持标签与滚动位置（M4、M5） | 确认：iPad 侧边栏、分栏设置与横竖屏适配（L2、L10） | 两者各自适配平台；myBV 多折叠/双屏形态 |
| 主题与个性化 | 确认：壁纸/内容/自定义种子色、6 种配色风格、对比度、深色/纯黑、封面取色、减少动效、布局强制切换（M13） | 确认：明暗、强调色/自定义颜色、字体字号、导航布局；完整主题商店仅有文档，公开源码未找到运行时（L10、L14） | 当前源码中 myBV 的主题系统更完整；LiLite 的商店能力待验证 |
| 插件 / 扩展 / 订阅源 | 未找到用户可安装插件、脚本、TVBox jar 或 JSON 订阅源机制 | 文档宣称：JavaScript 插件、QuickJS 沙盒、`lilite.*` API、剪贴板安装；公开源码未找到运行时（L15） | 不能把 LiLite 插件文档当成已确认功能 |
| 代理与网络设置 | 确认：HTTP/gRPC 独立代理、官方 CDN、备用地址、IPv4、GitHub 镜像、测速（M12） | 确认：HTTP CONNECT 代理、CDN 线路测速与优先线路、手动播放地址（L12） | myBV 的网络诊断与通道控制更细 |
| 日志与诊断 | 确认：日志/崩溃日志导出、设备信息、解码器信息、FPS、测速（M15） | 确认：诊断日志、版本与更新信息（L13） | myBV 的可见诊断工具更丰富 |
| 桌面小组件 | 确认：Manifest 注册继续观看、稍后再看、时间表、动态、刷刷、搜索 6 个 AppWidget；调度/刷新未做运行验证（M2） | 未找到 AppWidget / 桌面小组件实现 | myBV 多一类系统入口 |
| 纯净模式与内容过滤 | 确认：纯净模式只看已关注 UP 主，隐藏 Shorts、限制直播与部分 PGC 路由（M4） | 确认：推荐、评论、动态筛选；插件文档还宣称信息流过滤（L10、L15） | 两者路线不同：myBV 是全局模式，LiLite 更偏分项过滤 |
| SponsorBlock / 互动视频 | 确认：SponsorBlock 跳过/提交、高能曲线、互动视频分支、PGC 片头片尾（M16） | 确认：空降助手、章节、高能进度条、互动视频（L11） | 核心能力持平 |
| 音频 / 听视频 | 确认：后台听；未找到独立音乐详情或听视频队列 | 确认：音乐详情、音频投稿、听视频队列与歌词（L9） | LiLite 多完整音频产品线 |

## 5. 各自明确优势

### 5.1 myBV

- **电视体验是核心竞争力。** 从 Leanback 启动、TV 导航轨、方向键焦点恢复到评论图片预览的按键处理，都是围绕远距输入设计的，而不是把手机界面简单放大。
- **Android 多形态适配更完整。** 手机、平板、电视、折叠分屏与双面屏均有对应布局，且可以在设置里强制切换手机/平板/TV 模式。
- **HDR 与播放链路有深度。** 不仅列出 8K、HDR、Dolby Vision、HDR Vivid，还实现了 HDR Vivid 所需的 gRPC `fnval` 与清晰度请求，并提供 SurfaceView / TextureView / GLSurfaceView 三种渲染面。
- **网络与更新工具更完整。** HTTP/gRPC 独立代理、CDN、IPv4、GitHub 镜像、测速、日志、解码器信息、FPS 和应用内安装更新形成闭环。
- **系统入口更多。** 6 个 AppWidget、TV 桌面频道与纯净模式是 LiLite 当前源码中没有对应形态的能力。

### 5.2 LiLite

- **iOS 播放器能力更灵活。** mpv / AVPlayer 双内核、VideoToolbox 策略、系统 PiP、DLNA 与 AirPlay，组成比单一 ExoPlayer 更丰富的播放层。
- **离线库是完整产品，而不只是“下载文件”。** 队列、断点续传、分集管理、离线播放和缓存列表都有实现；myBV 目前更像把文件交给系统 DownloadManager。
- **账号与数据可迁移性更强。** 多账号钥匙串、推荐/取流/心跳角色路由、WebDAV 和加密数据包，覆盖了换机与多账号场景。
- **社区写入更完整。** 评论、回复、点赞、弹幕、动态和私信都有写接口；myBV 当前更偏“浏览与消费”。
- **字幕与音频工作流更细。** 第二字幕、本地 ASS/libass、字幕导出、听视频队列与歌词，都超出了基础播放所需。

## 6. 对 myBV 的启示

按用户可感知价值排序，建议优先评估以下方向，而不是单纯追求功能数量：

1. **先补“离线库”，再考虑更多内容源。** LiLite 的离线队列、断点续传、离线播放和缓存列表是完整闭环；myBV 当前 DASH 音视频分离且不自动合并，用户拿到文件后还需要外部工具。若要做，应同时解决合并、离线入口、账号权限与存储清理。
2. **把社区写入作为独立产品决策。** 评论发布/回复/点赞、弹幕发送、动态发布会显著扩大维护面和风控成本，但也是 LiLite 与 myBV 最明显的体验差距之一。可以先评估评论与弹幕写入，不必一次覆盖动态和私信。
3. **数据备份要与账号安全一起设计。** LiLite 的 WebDAV / 数据包很强，但 myBV 当前用户锁与纯净模式守护锁是明文存储。若增加账号或设置导出，应先引入 Android Keystore 加密，避免把现有明文凭据直接迁移出去。
4. **投屏可以作为移动端增强，不应动摇 TV 主线。** DLNA / AirPlay 对 iPhone 用户很自然；myBV 若增加 DLNA，应复用现有播放地址、账号权限与 CDN 选线，而不是另起一套解析逻辑。
5. **LiLite 的插件与主题商店适合作为研究方向，不宜直接列为必须补齐的短板。** 当前公开源码没有插件运行时，主题文档版本也高于 Manifest。若评估类似能力，先明确沙箱、权限、更新签名和失败回退，再决定是否值得投入。
6. **继续强化 myBV 的差异化。** TV 焦点、HDR Vivid、折叠/双屏、应用内更新和系统小组件是已经落地的优势；后续迭代应避免为了追求“功能表更长”而稀释电视体验。

## 7. 验证边界

- 本报告没有运行任一应用，不能据此判断稳定性、性能、耗电、兼容性或真实账号权限。
- “未找到”只表示在检查的提交和源码范围内未发现，不排除未发布分支、闭源组件或运行时下发能力。
- README 与源码不一致时，以源码可确认项为准，并保留不一致说明。
- LiLite 的插件运行时、完整主题商店、SDR 转 HDR / 插帧等宣传，未在本轮公开源码核对中确认。
- myBV 的 6 个 AppWidget 只确认了 Manifest 注册，未验证实际调度、刷新和 TV Launcher Channel 发布链路。
- 功能数量不适合直接排名：平台、内容权限、设备形态和交互范式的权重不同。

## 8. 证据索引

### 8.1 myBV

| 编号 | 主要证据 | 关键范围 |
| --- | --- | --- |
| M1 | [README](../README.md:7) | 第 7–9 行定位；第 27 行设备截图；第 49、57 行分发 |
| M2 | [AndroidManifest](../app/ui/src/main/AndroidManifest.xml:4) | 第 4–24 行 Leanback / PiP；第 121–143 行后台听与更新；第 154–219 行小组件 |
| M3 | [AppConfiguration](../buildSrc/src/main/kotlin/AppConfiguration.kt:19) | 第 19–35 行 SDK、JDK 与版本公式 |
| M4 | [TopLevel](../app/ui/src/main/kotlin/com/github/mytv/bv/ui/navigation/TopLevel.kt:12)、[HomeScreen](../app/ui/src/main/kotlin/com/github/mytv/bv/ui/feature/home/HomeScreen.kt:27) | 一级导航、纯净模式、首页五标签与折叠分屏 |
| M5 | [DeviceProfile](../app/ui/src/main/kotlin/com/github/mytv/bv/ui/designsystem/adaptive/DeviceProfile.kt:20)、[AppShell](../app/ui/src/main/kotlin/com/github/mytv/bv/ui/navigation/AppShell.kt:132) | 设备画像、导航外壳、TV 返回键 |
| M6 | [PlayerSupport](../app/ui/src/main/kotlin/com/github/mytv/bv/ui/feature/player/PlayerSupport.kt:23)、[Resolution](../player/shared/src/main/kotlin/com/github/mytv/bv/player/entity/Resolution.kt:6)、[VideoCodec](../player/shared/src/main/kotlin/com/github/mytv/bv/player/entity/VideoCodec.kt:7)、[PlayerMenuState](../player/ui/src/main/kotlin/com/github/mytv/bv/player/ui/PlayerMenuState.kt:190)、[AudioBalanceLevel](../player/shared/src/main/kotlin/com/github/mytv/bv/player/entity/AudioBalanceLevel.kt:13) | 当前播放内核、清晰度、编码、倍速与音频平衡 |
| M7 | [VideoPlayRepository](../bili-api/src/main/kotlin/dev/aaa1115910/biliapi/repositories/VideoPlayRepository.kt:234)、[HDR Vivid 文档](hdr-vivid-quality.md:37)、[渲染方式文档](video-render-mode.md:34) | 字幕、弹幕、心跳、HDR Vivid 与渲染面 |
| M8 | [BackgroundAudio](../app/ui/src/main/kotlin/com/github/mytv/bv/ui/feature/player/BackgroundAudio.kt:134)、[PictureInPicture](../app/ui/src/main/kotlin/com/github/mytv/bv/ui/feature/player/PictureInPicture.kt:51) | 后台听、MediaSession、PiP |
| M9 | [VideoDownloader](../app/shared/src/main/kotlin/com/github/mytv/bv/download/VideoDownloader.kt:40) | 第 40–49 行 DASH 分裂说明；第 93–169 行下载入队 |
| M10 | [CommentRepository](../bili-api/src/main/kotlin/dev/aaa1115910/biliapi/repositories/CommentRepository.kt:29)、[strings_video](../app/ui/src/main/res/values/strings_video.xml:9)、[DynamicCard](../app/ui/src/main/kotlin/com/github/mytv/bv/ui/feature/dynamic/DynamicCard.kt:439) | 评论只读、弹幕发送不支持、动态底部仅统计 |
| M11 | [LoginRepository](../bili-api/src/main/kotlin/dev/aaa1115910/biliapi/repositories/LoginRepository.kt:19)、[UserRepository](../app/shared/src/main/kotlin/com/github/mytv/bv/repository/UserRepository.kt:69)、[AccountSettings](../app/ui/src/main/kotlin/com/github/mytv/bv/ui/feature/settings/AccountSettings.kt:28)、[Prefs](../app/shared/src/main/kotlin/com/github/mytv/bv/util/Prefs.kt:221) | 登录方式、多账号、无痕、纯净模式与锁存储 |
| M12 | [NetworkSettings](../app/ui/src/main/kotlin/com/github/mytv/bv/ui/feature/settings/NetworkSettings.kt:45) | HTTP/gRPC 代理、CDN、API 切换、镜像与测速 |
| M13 | [AppearanceSettings](../app/ui/src/main/kotlin/com/github/mytv/bv/ui/feature/settings/AppearanceSettings.kt:77)、[BvTheme](../app/ui/src/main/kotlin/com/github/mytv/bv/ui/designsystem/theme/BvTheme.kt:87)、[CoverTheme](../app/ui/src/main/kotlin/com/github/mytv/bv/ui/designsystem/theme/CoverTheme.kt:57) | 主题来源、配色、对比度、深色与封面取色 |
| M14 | [UpdateManager](../app/ui/src/main/kotlin/com/github/mytv/bv/ui/feature/settings/UpdateManager.kt:40)、[UpdateInstaller](../app/ui/src/main/kotlin/com/github/mytv/bv/ui/feature/settings/UpdateInstaller.kt:29)、[AboutSettings](../app/ui/src/main/kotlin/com/github/mytv/bv/ui/feature/settings/AboutSettings.kt:93) | 检查、下载、安装与系统安装器回退 |
| M15 | [StorageSettings](../app/ui/src/main/kotlin/com/github/mytv/bv/ui/feature/settings/StorageSettings.kt:32)、[LogsScreen](../app/ui/src/main/kotlin/com/github/mytv/bv/ui/feature/tools/LogsScreen.kt:126)、[SpeedTestScreen](../app/ui/src/main/kotlin/com/github/mytv/bv/ui/feature/tools/SpeedTestScreen.kt:1)、[AboutSettings](../app/ui/src/main/kotlin/com/github/mytv/bv/ui/feature/settings/AboutSettings.kt:187) | 缓存、日志、测速、设备与解码器信息 |
| M16 | [VideoPlayerV3ViewModel](../app/shared/src/main/kotlin/com/github/mytv/bv/viewmodel/VideoPlayerV3ViewModel.kt:573) | SponsorBlock 与互动视频分支 |
| M17 | [HomeState](../app/ui/src/main/kotlin/com/github/mytv/bv/ui/feature/home/HomeState.kt:89)、[SearchState](../app/ui/src/main/kotlin/com/github/mytv/bv/ui/feature/search/SearchState.kt:49)、[SearchResult](../bili-api/src/main/kotlin/dev/aaa1115910/biliapi/http/entity/search/SearchResult.kt:108) | UGC 分区、搜索分类/筛选与直播搜索缺口 |
| M18 | [LiveRepository](../bili-api/src/main/kotlin/dev/aaa1115910/biliapi/repositories/LiveRepository.kt:23)、[PgcType](../bili-api/src/main/kotlin/dev/aaa1115910/biliapi/entity/pgc/PgcType.kt:3)、[PgcRepository](../bili-api/src/main/kotlin/dev/aaa1115910/biliapi/repositories/PgcRepository.kt:27) | 直播能力、PGC 类型与索引 feed |
| M19 | [VideoActionRepository](../bili-api/src/main/kotlin/dev/aaa1115910/biliapi/repositories/VideoActionRepository.kt:40)、[HistoryRepository](../bili-api/src/main/kotlin/dev/aaa1115910/biliapi/repositories/HistoryRepository.kt:23)、[ToViewRepository](../bili-api/src/main/kotlin/dev/aaa1115910/biliapi/repositories/ToViewRepository.kt:21)、[FollowingSeasonViewModel](../app/shared/src/main/kotlin/com/github/mytv/bv/viewmodel/user/FollowingSeasonViewModel.kt:35)、[FavoriteViewModel](../app/shared/src/main/kotlin/com/github/mytv/bv/viewmodel/user/FavoriteViewModel.kt:92) | 点赞投币收藏关注、历史、稍后再看、追番与收藏类型边界 |

### 8.2 LiLite

| 编号 | 主要证据 | 关键范围 |
| --- | --- | --- |
| L1 | [README](https://github.com/liuliuya2333/LiLite/blob/9005fe3f3a4b31b0af5f805dd6088da566135416/README.md#L19-L35) | 第 19–35 行平台与功能；第 51–63 行分发；第 74–75 行快照说明 |
| L2 | [Info.plist](https://github.com/liuliuya2333/LiLite/blob/9005fe3f3a4b31b0af5f805dd6088da566135416/Resources/Info.plist#L7-L21)、[Xcode 工程](https://github.com/liuliuya2333/LiLite/blob/9005fe3f3a4b31b0af5f805dd6088da566135416/LiLite.xcodeproj/project.pbxproj#L219-L266) | 版本、后台音频、局域网投屏、设备族与平台 |
| L3 | [PlaybackEngine](https://github.com/liuliuya2333/LiLite/blob/9005fe3f3a4b31b0af5f805dd6088da566135416/Sources/PiliNative/Playback/PlaybackEngine.swift#L5-L117)、[MPV-MIGRATION](https://github.com/liuliuya2333/LiLite/blob/9005fe3f3a4b31b0af5f805dd6088da566135416/MPV-MIGRATION.md#L50-L92) | 双内核、PiP、AirPlay / DLNA 与 HDR 限制 |
| L4 | [PlaybackOptions](https://github.com/liuliuya2333/LiLite/blob/9005fe3f3a4b31b0af5f805dd6088da566135416/Sources/PiliNative/Playback/PlaybackOptions.swift#L4-L137)、[DecoderOptions](https://github.com/liuliuya2333/LiLite/blob/9005fe3f3a4b31b0af5f805dd6088da566135416/Sources/PiliNative/Decoder/DecoderOptions.swift#L42-L109) | 画质、音轨、编码与解码策略 |
| L5 | [SubtitlePicker](https://github.com/liuliuya2333/LiLite/blob/9005fe3f3a4b31b0af5f805dd6088da566135416/Sources/PiliNative/Playback/SubtitlePicker.swift#L100-L180)、[DanmakuStylePanel](https://github.com/liuliuya2333/LiLite/blob/9005fe3f3a4b31b0af5f805dd6088da566135416/Sources/PiliNative/Settings/DanmakuStylePanel.swift#L48-L92)、[BulletComposer](https://github.com/liuliuya2333/LiLite/blob/9005fe3f3a4b31b0af5f805dd6088da566135416/Sources/PiliNative/Danmaku/BulletComposer.swift#L99-L137) | 字幕导入导出、弹幕样式与发送 |
| L6 | [Downloads](https://github.com/liuliuya2333/LiLite/blob/9005fe3f3a4b31b0af5f805dd6088da566135416/Sources/PiliNative/Offline/Downloads.swift#L6-L104)、[OfflinePlayingList](https://github.com/liuliuya2333/LiLite/blob/9005fe3f3a4b31b0af5f805dd6088da566135416/Sources/PiliNative/Offline/OfflinePlayingList.swift#L3-L27) | 离线队列、后台下载与缓存播放列表 |
| L7 | [QRLogin](https://github.com/liuliuya2333/LiLite/blob/9005fe3f3a4b31b0af5f805dd6088da566135416/Sources/PiliNative/Account/QRLogin.swift#L76-L90)、[CookieLogin](https://github.com/liuliuya2333/LiLite/blob/9005fe3f3a4b31b0af5f805dd6088da566135416/Sources/PiliNative/Account/CookieLogin.swift#L3-L68)、[Accounts](https://github.com/liuliuya2333/LiLite/blob/9005fe3f3a4b31b0af5f805dd6088da566135416/Sources/PiliNative/Account/Accounts.swift#L32-L90)、[Settings](https://github.com/liuliuya2333/LiLite/blob/9005fe3f3a4b31b0af5f805dd6088da566135416/Sources/PiliNative/Settings/Settings.swift#L372-L375)、[WebBackup](https://github.com/liuliuya2333/LiLite/blob/9005fe3f3a4b31b0af5f805dd6088da566135416/Sources/PiliNative/Settings/WebBackup.swift#L49-L140)、[DataPackPanel](https://github.com/liuliuya2333/LiLite/blob/9005fe3f3a4b31b0af5f805dd6088da566135416/Sources/PiliNative/Settings/DataPackPanel.swift#L37-L166) | 登录方式、多账号、角色、WebDAV 与数据包 |
| L8 | [HistoryLibrary](https://github.com/liuliuya2333/LiLite/blob/9005fe3f3a4b31b0af5f805dd6088da566135416/Sources/PiliNative/Library/HistoryLibrary.swift#L90-L170)、[FavoriteHub](https://github.com/liuliuya2333/LiLite/blob/9005fe3f3a4b31b0af5f805dd6088da566135416/Sources/PiliNative/Library/FavoriteHub.swift#L3-L46)、[CloudLibrary](https://github.com/liuliuya2333/LiLite/blob/9005fe3f3a4b31b0af5f805dd6088da566135416/Sources/PiliNative/Library/CloudLibrary.swift#L189-L256)、[Subscriptions](https://github.com/liuliuya2333/LiLite/blob/9005fe3f3a4b31b0af5f805dd6088da566135416/Sources/PiliNative/Library/Subscriptions.swift#L15-L70) | 历史、收藏、云端同步与订阅 |
| L9 | [DiscoveryContracts](https://github.com/liuliuya2333/LiLite/blob/9005fe3f3a4b31b0af5f805dd6088da566135416/Sources/PiliNative/Discover/DiscoveryContracts.swift#L3-L24)、[SearchHistoryStore](https://github.com/liuliuya2333/LiLite/blob/9005fe3f3a4b31b0af5f805dd6088da566135416/Sources/PiliNative/Discover/SearchHistoryStore.swift#L1-L40)、[MusicPage](https://github.com/liuliuya2333/LiLite/blob/9005fe3f3a4b31b0af5f805dd6088da566135416/Sources/PiliNative/Discover/MusicPage.swift#L3-L24)、[ListenSource](https://github.com/liuliuya2333/LiLite/blob/9005fe3f3a4b31b0af5f805dd6088da566135416/Sources/PiliNative/Audio/ListenSource.swift#L93-L98)、[CreatorCatalog](https://github.com/liuliuya2333/LiLite/blob/9005fe3f3a4b31b0af5f805dd6088da566135416/Sources/PiliNative/Social/CreatorCatalog.swift#L3-L41)、[LiveViews](https://github.com/liuliuya2333/LiLite/blob/9005fe3f3a4b31b0af5f805dd6088da566135416/Sources/PiliNative/Live/LiveViews.swift#L23-L70) | 内容范围、搜索域与历史、音频、漫画与直播 |
| L10 | [NavigationRules](https://github.com/liuliuya2333/LiLite/blob/9005fe3f3a4b31b0af5f805dd6088da566135416/Sources/PiliNative/Settings/NavigationRules.swift#L45-L128)、[Settings](https://github.com/liuliuya2333/LiLite/blob/9005fe3f3a4b31b0af5f805dd6088da566135416/Sources/PiliNative/Settings/Settings.swift#L273-L330) | 导航定制、外观、播放、弹幕与过滤设置 |
| L11 | [SponsorRules](https://github.com/liuliuya2333/LiLite/blob/9005fe3f3a4b31b0af5f805dd6088da566135416/Sources/PiliNative/Playback/SponsorRules.swift#L11-L80)、[PlaybackPreferences](https://github.com/liuliuya2333/LiLite/blob/9005fe3f3a4b31b0af5f805dd6088da566135416/Sources/PiliNative/Settings/PlaybackPreferences.swift#L150-L273) | 空降助手、后台/PiP、手势、字幕与键盘 |
| L12 | [APIProxyPanel](https://github.com/liuliuya2333/LiLite/blob/9005fe3f3a4b31b0af5f805dd6088da566135416/Sources/PiliNative/Settings/APIProxyPanel.swift#L3-L44)、[VODLineSettings](https://github.com/liuliuya2333/LiLite/blob/9005fe3f3a4b31b0af5f805dd6088da566135416/Sources/PiliNative/Settings/VODLineSettings.swift#L34-L101)、[ArchiveSourceEditor](https://github.com/liuliuya2333/LiLite/blob/9005fe3f3a4b31b0af5f805dd6088da566135416/Sources/PiliNative/Playback/ArchiveSourceEditor.swift#L56-L104) | 代理、CDN 测速与手动播放地址 |
| L13 | [ReleaseUpdates](https://github.com/liuliuya2333/LiLite/blob/9005fe3f3a4b31b0af5f805dd6088da566135416/Sources/PiliNative/Settings/ReleaseUpdates.swift#L50-L148)、[DiagnosticJournal](https://github.com/liuliuya2333/LiLite/blob/9005fe3f3a4b31b0af5f805dd6088da566135416/Sources/PiliNative/Settings/DiagnosticJournal.swift#L160-L190) | GitHub 更新检查与诊断日志 |
| L14 | [ThemePicker](https://github.com/liuliuya2333/LiLite/blob/9005fe3f3a4b31b0af5f805dd6088da566135416/Sources/PiliNative/Settings/ThemePicker.swift#L63-L114)、[主题文档](https://github.com/liuliuya2333/LiLite/blob/9005fe3f3a4b31b0af5f805dd6088da566135416/docs/themes.md#L13-L45) | 当前强调色实现与主题商店版本不一致 |
| L15 | [插件文档](https://github.com/liuliuya2333/LiLite/blob/9005fe3f3a4b31b0af5f805dd6088da566135416/docs/plugins.md#L3-L61)、[最新提交](https://github.com/liuliuya2333/LiLite/commit/9005fe3f3a4b31b0af5f805dd6088da566135416) | JavaScript 插件宣称；公开源码未找到运行时 |
| L16 | [Discussion](https://github.com/liuliuya2333/LiLite/blob/9005fe3f3a4b31b0af5f805dd6088da566135416/Sources/PiliNative/Social/Discussion.swift#L1267-L1349)、[Compose](https://github.com/liuliuya2333/LiLite/blob/9005fe3f3a4b31b0af5f805dd6088da566135416/Sources/PiliNative/Social/Compose.swift#L385-L423)、[MessageComposer](https://github.com/liuliuya2333/LiLite/blob/9005fe3f3a4b31b0af5f805dd6088da566135416/Sources/PiliNative/Social/MessageComposer.swift#L45-L115) | 评论写入、动态发布与私信 |
