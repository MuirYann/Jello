# Jello Recording Studio：视觉与交互说明

> 本目录保留的是历史深色设计原型。B25pre8 实际采用浅色界面，当前录制能力与限制以[项目 README](<../../README.md>)为准。

[打开离线交互稿](<jello-recording.html>)。单个 HTML 已内嵌项目字体、SVG 图标和原创体素插画，可直接双击打开，无网络、库或构建依赖。

本交付只负责设计与交互演示。所有录制、玩家击杀、文件大小和日期都是演示数据；播放是在静态插画上推进时间线，导出是明确标注的计时模拟，不调用 Minecraft、原生录制、编码器、磁盘保存或上传接口。

## 页面与交付

| 入口 | 视觉稿 | 主要内容 |
|---|---|---|
| Recordings | [列表](<jello-recording-list.png>) | 搜索、排序、击杀筛选、封面、逐条重命名、时长、击杀徽章、Edit / Export |
| Settings | [导出设置](<jello-recording-settings.png>) | 预览、分辨率、FPS、组合 Sigma HUD / GUI 开关、文件名与估算 |
| Export progress | [导出演示](<jello-recording-exporting.png>) | 静态预览、AVI 文件信息、明确标注的 Demo progress、暂停、继续、取消确认 |
| Editor | [全屏剪辑](<jello-recording-editor.png>) | 播放、定位、I/O 范围、速度、Split、Cut segment、Undo、Reset 与玩家击杀节点 |
| Store | [Content Store 参考稿](<../content-store/jello-content-store.png>) | 侧栏、顶栏与颜色参考；复用现有 Content Store 的原始封面 |

补充状态：[隐藏 UI](<jello-recording-editor-hidden.png>)、[隐藏后返回确认](<jello-recording-editor-confirm.png>)。四张录制核心视觉稿与两张补充状态图均为 1440 × 900。

## 视觉基准

沿用现有 [Content Store 模板](<../content-store/prototype.template.html>) 和 [颜色/字体说明](<../content-store/jello-content-store-spec.md>)。强调色取实际项目的 Jello 蓝，不按文字参考替换为粉色。

| 角色 | 色值 / 尺寸 | 用途 |
|---|---|---|
| 主面板与顶栏 | `#14161A` | 完全不透明的应用背景 |
| 侧栏 | `#111317` | 标准宽度 **168 px**，与已有 Store 一致 |
| 次级表面 | `#1A1F26` | 文件、设置、进度、确认弹窗 |
| 输入表面 | `#23262C` | 搜索、选择、文件名 |
| 边界 | `#2A2E36` | 卡片和模块间隔 |
| 主文字 | `#F1F2F5` | 标题、操作 |
| 次级 / 辅助文字 | `#B0B6C0` / `#8C96A4` | 解释、文件属性、时间 |
| Jello 蓝 | `#29A6FF` | 选中 Tab、主操作、进度、时间线、击杀节点 |
| 蓝色悬浮 / 浅底 | `#29B8FF` / `#192F43` | 操作反馈与弱选中底 |
| 蓝色上的文字 | `#071928` | 亮蓝填充上的深色文字 |
| 外窗 | `1240 × 810`，不超过视口 90% 高 | 1440 × 900 主展示视口居中 |
| 主区间距 | 左右 28，上 25，下 22 | Store / 列表 / 设置 / 进度共用 |
| 顶栏 / 外圆角 | 68 高 / 24 圆角 | 标准桌面规格 |

字体直接复用已有交付中的 Helvetica Neue Light / Medium 和 SF UI Display Regular；中文回退到系统 Microsoft YaHei。大标题保留轻字重，时间与数字使用等宽数字特性。普通控件保持细线图标、清楚的蓝色键盘焦点。

窗口后方、每张封面与全屏编辑器均复用现有 Content Store 的原创体素插画，资源内容逐字节保留。UI 不使用通用渐变背景、磨砂或玻璃面板。插画本身保留原来的天空和雾气绘制。

## 共享外壳与列表

左侧含 Workspace 与 Make a clip 两个分组；当前入口只用蓝色图标、文字和窄指示线。账户区与 Keyboard guide 固定在底部。顶栏使用统一的 Store / Recordings / Settings / Export progress 分段导航，当前项为蓝色胶囊。主内容区独立滚动，侧栏和顶栏不随内容消失。

列表每条录制拥有原创体素封面、名称、独立重命名按钮、日期、演示大小、世界信息、时长、击杀徽章和 Edit / Export。无击杀也保留 `0 kills`，避免误以为数据缺失。悬浮封面时显示播放入口；键盘聚焦也显示。

搜索实际过滤名称和世界；支持 Newest、Name、Most kills 排序。All / 5+ kills / No kills 为单选筛选，空结果提供恢复入口。重命名采用模态框，验证空名及文件名保留字符；保存后同步列表和默认导出文件名，取消不改变数据。全部只保留在当前浏览器会话。

## 设置与导出边界

原型默认展示 **1920 × 1080、30 FPS、静音 AVI / MJPEG**。源画面尺寸与最多 1080p / 30 FPS 的边界仅是原型制作时的设计参考；1440p、2160p 和 60 / 120 FPS 选项在该原型中作为设计探索。B25pre8 当前的实际录制能力与限制以[项目 README](<../../README.md>)为准，原型中的文案和估算不构成当前原生能力承诺。

`Include Sigma HUD / GUI` 只有**一个组合开关**。下面分开解释两类内容：

- **HUD**：快捷栏、准星及游戏内状态指示。
- **GUI**：录制时打开的菜单、屏幕与面板。

实际录制模型包含世界画面与组合 Sigma overlay 两个轨道，HUD 和 GUI 属于同一 overlay。开关同时包含或排除它们；不提供误导性的独立轨道开关。预览会同步显示或移除这两类演示元素。编辑器按钮、时间线、击杀标记始终不属于视频输出。

文件名与后缀分开显示，输出范围和速度从编辑器带入。体积为明确标注的估计值，不是真实编码结果。Start demo export 进入进度页；该页固定出现 `SIMULATED EXPORT` 和 `Demo progress — not an actual export.`。

进度以本地计时器推进，暂停冻结数值、继续恢复，取消前确认；确认取消回到保留参数的 Settings。完成态直接写明 **No file was created**，不提供伪造的下载或打开文件夹动作。未从设置启动时，Export progress 入口展示静止的 42% 演示状态。

## 全屏编辑器

编辑器覆盖整个视口，脱离外窗的侧栏与 Tab。中央仍是原始体素场景。底部为不透明控制台，包含播放、起点、前后 5 秒、精确毫秒时间、速度和可点击/拖动时间线。静态插画上方明确标注 `DEMO PLAYBACK · STILL ARTWORK`。

蓝色菱形及右侧 Player kills 对应同一组演示击杀时间；点击任一节点精确定位，列表中的当前事件同步高亮。播放按钮旁的两个圆形箭头可循环跳转上一个 / 下一个击杀；K 或 Kills 按钮同时显示 / 隐藏击杀时间戳面板与时间线节点，不改变实际编辑。

- **I/O**：将当前播放头设为输出入点 / 出点；拒绝倒置范围。
- **Split**：在当前播放头增加边界，重复边界和端点会给出提示。
- **Cut segment**：移除播放头所在的片段；片段由 I/O 和 Split 边界界定。至少保留一个片段，先 Split 再剪掉一段。移除片段在轨道上用深色虚线区域表示。
- **Speed**：0.5× / 1× / 1.5× / 2× 同时影响演示播放与输出时长计算。
- **Undo**：恢复最近的范围、分割、剪切、速度或重置操作。
- **Reset**：确认后恢复完整片段与 1×；重置仍可 Undo。
- **Use edit**：保留修改并进入 Settings。

**Hide UI** 隐藏顶部信息、所有剪辑控件、时间线、事件面板、演示 HUD/GUI 与页面页脚。整个视口只剩原始场景和 **Back + Enable UI** 两个按钮。H 或 Enable UI 恢复。

**Back / Esc** 无论 UI 是否隐藏，都打开 Leave the editor 确认：Keep editing、Discard & back、Save & back。取消保留当前编辑和隐藏状态；Discard 恢复打开编辑器时的快照；Save 保留并返回原页面。

## 键盘、可访问性与适配

| 快捷键 | 行为 |
|---|---|
| `/` | 切至列表并聚焦搜索 |
| Tab / Shift+Tab | 焦点移动；模态框内循环 |
| Tab 组中的 ← / → / Home / End | 切换共享页面并移动焦点 |
| Space | 编辑器播放 / 暂停 |
| ← / → | 编辑器前后 5 秒；Shift 时为 0.04 秒 |
| I / O | 入点 / 出点 |
| S / Delete | Split / Cut segment |
| Ctrl+Z（或 Cmd+Z） | Undo |
| R | Reset 确认 |
| K | 显示 / 隐藏击杀节点与时间戳面板 |
| H | Hide UI / Enable UI |
| Esc | 优先关闭模态框；编辑器中触发 Back 确认 |

所有图标按钮提供可访问名称；开关有 `role=switch` 与说明关联；Tab、单选筛选、FPS 组均暴露选中状态；进度提供 `role=progressbar`；通知提供 `role=status`。弹窗使用 `aria-modal`，背景设为 inert、限制焦点、关闭后恢复焦点。支持系统减少动态效果。

标准桌面侧栏维持 168；880 以下缩为图标侧栏，640 以下将设置与导出两列变为单列。窄屏保留主要点击区并允许主内容纵向滚动；编辑器工具自动换行。

## 验证与复现

[静态检查记录](<static-validation.json>) 包含 15 项源码与资源检查，覆盖内联脚本语法、资源内嵌与复用、演示文案、页面结构及交互实现标记。[状态检查记录](<state-validation.json>) 包含 31 项检查，在最小 DOM stub 中执行交付 HTML 的实际内联脚本，覆盖重命名、导出演示暂停/取消/完成、时间线、击杀定位、Split/Cut/Undo/Reset、隐藏 UI、返回确认与保存/丢弃等状态变化。

两份报告均为 `browserVerified: false`。这些检查不证明真实浏览器中的渲染、几何尺寸、焦点、可访问性或截图效果；当前没有完成的浏览器视口验证报告。现有 PNG 仅作为历史视觉稿保留，不作为本次浏览器验证通过的证据。

可使用现有 Node 分别运行 `node design/recording/tools/static_check.mjs` 和 `node design/recording/tools/interaction_state_check.mjs`，只更新当前目录中的两份 JSON 报告，不启动浏览器。

复现用的 [资源内嵌脚本](<tools/build_assets.py>) 只读取原 [Content Store HTML](<../content-store/jello-content-store.html>) 中的 data URI；[浏览器脚本](<tools/render_and_check.mjs>) 只依赖 Node 内置模块、Microsoft Edge 与 CDP，作为后续浏览器复现入口；[联系表脚本](<tools/make_contact_sheet.py>) 使用 Pillow，并要求先备齐其输入截图。脚本、浏览器 profile、检查记录和所有输出均限制在当前设计目录。交互源码为 [模板](<prototype.template.html>)，再次构建会生成主 HTML。
