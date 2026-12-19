# 控制页的导航、动效和触觉

## 参考实现

本轮对照 [Essentials 18a12e2](https://github.com/sameerasw/essentials/tree/18a12e2bca76807af12980d7221ad5ff3b4803f0) 的 Compose 源码。下表中的文件都位于参考项目的 `app/src/main/java/com/sameerasw/essentials` 目录。

| 文件 | 原项目的做法 | 底盘控制的实现 |
| --- | --- | --- |
| `MainActivity.kt` | `HorizontalPager` 管理页面。相邻页滑动，跨页先定位，再用 `graphicsLayer` 做缩放、位移与淡入 | 用同一个 PagerState 驱动页面和 Dock，跨页从 96% 缩放恢复。开启减少动画时直接定位 |
| `ui/components/EssentialsFloatingToolbar.kt` | Material 3 Expressive 浮动工具栏。测量各项的边界，分别驱动胶囊两端，按覆盖比例改变图标颜色。长按进入工具栏配置 | 四个固定等宽触区，位置以页为单位。点击时前缘先到、后缘回弹，直接拖动时读取实际页偏移。只在工具栏所在的绘制层处理遮色 |
| `ui/components/AnimatedToolbarIcon.kt` | 对选中图标单独播放弹跳、旋转等效果 | 图标分别做缩放、旋转、升降、摆动，首次载入和减少动画时跳过 |
| `utils/ui/HapticUtil.kt` | 按交互类型和 Android 版本选择系统触感，支持分段反馈 | 点击、跨格、连续调节和急停使用不同系统反馈。旧版本回退到 CLOCK_TICK，尊重系统触感设置 |

参考项目使用 Compose BOM 2026.06.01 和 Material 3 1.5.0-alpha24。本项目用已有的 Compose Foundation、Material 3 和平台触觉接口实现，未引入实验版工具栏依赖。

## Orion 组件和布局

[Orion Design](https://github.com/liueggy/eggy-skills/tree/main/skills/orion-design) 的组件规则在现有 Compose 主题下实现，颜色跟随系统动态配色和浅色、深色主题。项目使用的 Material 3 版本没有 Expressive MotionScheme，因此用 Compose 的弹簧和补间实现过渡。

- 状态栏与诊断数据采用分组圆角。外角 28 dp、内角 4 dp，组内间距 2 dp。急停使用独立的错误色按钮。
- 行走方式、云台模式和蓝牙筛选共享单选控件。选中时圆角从 16 dp 变为 28 dp，重复选择不重发命令。蓝牙设备行只有一个点击目标，按压会改变图标底形，取消后不发起连接。
- Dock 保持四个等宽触区。选中项展开文字，宽度不足时只显示图标，所有选项保留读屏名称。短屏将轮速移到方向键下方，速度滑块可通过上下滚动访问。
- 诊断页的“减少动画”整行可切换。系统关闭动画或用户打开这个选项时，Dock、模式切换、仪表和三维预览共用同一设置。系统触觉设置单独生效。

## 手势和控制安全

- 点击由四个可访问的 Tab 处理。拖动从整个 Dock 接收指针，在横向位移超过系统触摸阈值后接管事件，防止抬手时触发原按钮。
- 手指位置换算为连续页坐标，减去左右内边距，再以每格中心为整数页。拖动时允许反向，越过首尾时停在边界。松手吸附到最近的页面。系统取消、第二指加入 Dock 或移出纵向容差时回到拖动开始前的页面。
- 预览过程中不提交途经页。页面切换开始时如有运动，调用已有的停止逻辑。最终选择交由 ViewModel 再次检查。急停在 Pager 之外。
- 速度条的动画值在 Canvas 绘制时读取，避免每帧重新组合整块行走面板。OpenGL 模型沿用原有独立线程及静止等待逻辑。

## 复查步骤

1. 在具备原项目签名配置、JDK 21 和 Android SDK 36.1 的环境运行 `./gradlew :app:testDebugUnitTest :app:assembleDistribution`。分发包启用 R8、资源压缩并关闭调试，CI 继续使用仓库的固定签名。
2. 在手机上分别展开、收起三维模型，连续执行行走 → 诊断 → 云台，用系统跟踪工具的 FrameTimeline 对照相同设备和刷新率下的慢帧。构建体积、模拟器截图和功能测试均无法证明真机帧率。
3. 在无运动风险的测试环境中验证滑块、摇杆、云台和升降按住操作。检查翻页、取消和急停时发出的停止帧及底盘反馈。系统振动关闭时不应强制振动。
