# 参考 GxuToolboxApp 的可借鉴点（分析报告）

> 状态：**分析稿（未改任何代码，仅新增本文档）**
> 参考项目：[GxuTool/GxuToolboxApp](https://github.com/GxuTool/GxuToolboxApp)（main 分支，`4b4a721`，2026-09-07）
> 分析对象：本项目「西大课栈」`/root/code/android/GxuScheduleAPP`（`main` @ `91fb663`）
> 方法：把参考仓库 `git clone --depth 1 --branch main` 到 `/tmp/GxuToolboxApp`，按「教务/认证层」「功能与产品面」「工程与架构」三条线并行精读，
> 再与本项目 `gxuJwxtJavaClient`（4.8k 行 Java 客户端 + 1344 行 `docs/api.md`）、`app/` 侧 service/UI、以及 `docs/` 下既有方案文档逐条对照。
> 关键结论都有代码行号或实测依据，不靠"看 README 感觉"。

---

## 0. 一句话结论

**参考项目是「功能广、工程浅」的逆向工具箱，我们是「认证深、面积窄」的工程化课表 App。**

正确的借鉴方式不是照着它补入口，而是三件事：

1. **把它当"教务还有哪些接口值得挖"的线索库**：教务通知、评教、考勤、教师信息、CAS 统一认证、班级课表列表等接口知识，我们 `docs/api.md` 里还没有；
2. **优先把自家 `gxuJwxtJavaClient` 已经买到、但 App 一直没接的能力接上 UI**（空闲教室、班级课表、选课确认、成绩全量、线上上课地址、等级考试）——这是相对参考项目的**最大后发优势**，几乎零新接口成本；
3. **认证/解析/课表渲染/导出/小组件/构建发布保持现状**，参考项目在这几块全面弱于我们，照抄就是回退。

> 法律边界：参考仓库**没有 LICENSE 文件**（既非 MIT 也非 Apache），按"保留所有权利"理解。本报告只提炼**思路、算法、接口路径与字段语义**，不复用其源码；落地一律「思路重写」。

---

## 1. 两个项目到底是什么

| 维度 | 参考 GxuToolboxApp | 本项目 西大课栈 |
|---|---|---|
| 定位 | 广西大学「工具箱」：课表只是 19 个入口之一 | 课表为核心 + 教务导入/成绩/考试/绩点/小组件 |
| 技术栈 | React Native 0.84 + TypeScript + zustand + zod + axios | 原生 Kotlin + ViewBinding + Room + OkHttp（无 Retrofit） |
| 代码体量 | `src/` ≈ 29k 行，`screens`+`features` 占 15k；无独立数据层 | 118 个 Kotlin 文件；独立 Java 客户端模块 4.8k 行 + 1072 行测试 |
| 测试 | **0 个测试文件**（`jest.config.js` 只有 preset） | 18 个测试文件（迁移/策略/解析/Toast/周分组）+ Java 客户端 30+ 例 |
| 发布 | 静态 `version.json` + APK 下载；Dockerfile 破损；keystore 密码明文入库 | 自建 Go 更新服务 + 正式/Beta 双渠道 + GH Actions + `beta_release.py` |
| 数据 | AsyncStorage 整包 JSON，无迁移语义 | Room + 14→18 迁移链 + schema 快照 + 迁移测试 |
| 明显短板 | 双份登录实现、死代码（`domParser.ts` 无引用）、调试 `console.log` 留生产、硬编码魔法值 | 功能面积窄；工具页 7 个"功能开发中"占位；App 内零帮助入口 |

**结论先行**：参考项目的价值不在"入口多"，而在"把 JWXT 数据榨干"的野心；它的工程实现本身不能当范本。

---

## 2. 结论一：真正的金矿是「客户端已有、App 没接」

`gxuJwxtJavaClient` 对外有 **10 个业务模块 / 26 个门面方法**，App 实际只调了 **7 个方法**（`profile().profile`、`schedule().personal/adjustmentRecords/classDetail`、`grades().term/detail`、`exams().schedules`）。

| 客户端能力（已实现、已文档化） | 能直接落地的功能 | 真正缺口 | 建议 |
|---|---|---|---|
| `ClassroomModule`（`search/periodOptions/currentWeek/dates`，api.md §7） | **空闲教室查询** | `search()` 里 `qssj/jssj` 写死为空（`ClassroomModule.java`），不传节次只能拿到全部 1730 个教室；**需先抓包确认"周次/星期"参数** | **批次 A（A3）**，替换工具页「教室查询」占位 |
| `ScheduleModule.classDetail`（api.md §4.7） | **班级课表** | App 只在导入时用它算学期起始日，结果直接丢弃（`JwxtImportService.kt`） | **批次 C（C1）**，本班版几乎零后端成本 |
| `SelectionModule`（只读，api.md §8） | **选课核对**：已选课程 / 未确认学分 / 是否确认 / 未出成绩课程 / 选课名单 | 无（模块设计上就只读，不做写操作） | **批次 B（B3）**，开学第一周刚需 |
| `GradeModule.all()`（api.md §5.1，`xnm/xqm` 空 = 全部） | **GPA 一键计算** 从"逐学期串行 N 次请求"变 1 次 | 无 | **批次 A（A7）**，`GpaActivity` 现在按 `SemesterManager.getAll()` 逐学期拉取，每学期一次请求且都可能触发重登 |
| `OnlineLearningModule.addresses`（api.md §11） | 线上上课地址 / 平台 / QQ 群号 | 无 | **批次 C（C3）** |
| `ProfileModule.exams()`（api.md §3.7） | CET-4/6 等级考试成绩 | 无 | **批次 C（C5）**，一年两次 |
| `TeachingPlanModule` / `MenuModule` / `schedule().teacher` | 教学计划列表 / 菜单直达 / 教师课表 | 计划详情接口未实测且返回空；菜单需要 WebView 会话 | **不建议**（价值低或成本高） |

> 换算：客户端已实测/文档化的 **60+ 个端点**，App 只用了 7 个左右。**把工具页 7 个占位换成这批只读能力，是投入产出比最高的一条路。**

---

## 3. 结论二：参考项目独有的新能力线索（我们完全没有）

这些是参考项目真正挖出来的"别的系统"，按价值/成本排序：

| 能力 | 系统 / 接口（来自参考实现） | 数据稳定性 | 建议 |
|---|---|---|---|
| **教务通知（调课/停课/教务消息）** | `POST /jwglxt/xtgl/index_cxDbsy.html?doType=query`（`sfyy=1` 未读 / `2` 已读，`flag=1`，`queryModel.showCount=150`；返回 `items[].xxnr` 自然语言 + `cjsj`）——**我们 api.md 未记录** | 中 | **批次 B（B4）**：只做"未读角标 + 列表"，结构化解析只作增强、原文必须完整展示 |
| **教师信息** | `prof.gxu.edu.cn/backend/openapi/openSearch/...`（`findByCondition?xm=`、`getTeachInfoByGH?GH=`、按姓氏首字母），**无鉴权 GET** | 中（无 SLA） | **批次 C（C4）**：先做"课程详情点教师名 → 信息 sheet"，只展示公开字段 |
| **期末学生评价（评教）** | `/jwglxt/xspjgl/xspj_cxXspjIndex.html?...N401605` 列表 → `xspj_cxXspjDisplay.html` HTML 详情 → `xspj_bcXspj.html` 保存 / `xspj_tjXspj.html` 提交 | 低（写操作、窗口短、HTML 结构易变） | **只做入口 + 截止提醒 + 教程**；明确**不做**"一键全满意并提交" |
| **考勤系统（一卡通域名）** | `https://yktuipweb.gxu.edu.cn`：验证码 `account/getVerify`、AES-ECB 写死密钥的 `loginCheck`、`Authorization: Token`、`personalData/getPersonalData`、`rank/selectByStudent` | 低（第三方、验证码、密钥硬编码） | **先外链 + 教程**；需求确认后再立项（6–10 人日 + 持续维护） |
| **统一认证 CAS（SSO）** | `ca.gxu.edu.cn:8443/zfca/v2/getPubKey`、`login?service=`（**密码倒序后 RSA 加密** + `execution`），为各系统换 cookie | 中 | **不做**，仅把流程作为接口知识存档 |
| **物理实验 / 金工实训** | `pec.gxu.edu.cn`（CAS + SOAP）、`xlzxms.gxu.edu.cn`（CAS 换 studentCode 再换 token） | 低 | **不做**，外链 + 教程 |
| **学校文件（OA）** | `oa.gxu.edu.cn/api/gxuoa`（独立账号 + Bearer token） | 中 | **不做**（多一套账号体系、低频） |
| **全校实时课表** | 逐学院拉班列表 → 每班各拉一次课表（N 次请求） | 低 | **不照抄**；被"班级课表"覆盖 80% 场景 |

> 注意：参考项目**并没有做"空闲教室"**（全仓无 `cdjy`/空教室相关代码）。空教室是我们客户端已有而 App 未接的能力，不属于"参考有我们没有"。

---

## 4. 结论三：参考项目最值得抄的是「产品化细节」

这些是低成本、立竿见影、和"功能多少"无关的体验项：

| # | 做法 | 参考实现 | 我们的落点 | 优先级 |
|---|---|---|---|---|
| 1 | **页面级帮助入口**：标题右侧一个 `?`，按页面标题查「标题→文档 URL」映射表，缺省回文档首页 | `HelpButton.tsx` + `toolDocs.ts` | `ToolbarExt.setupPageHeader` 增加可选 `helpUrl`；文档源用仓库根 `使用教程.md`（144 行，已很完整）转内置页；**App 内目前零帮助入口** | **P0** |
| 2 | **做不了的功能宁可注释掉，不放"功能开发中"占位** | `ToolboxIndex.tsx` 里 3 个入口被注释 | 工具页 7 个占位：删 3（食堂菜谱/番茄钟/快速笔记）、外链 2（图书馆/校园卡）、替换 2（教室查询→空闲教室、校园地图→校园地点） | **P0** |
| 3 | **反馈带设备/版本上下文** | 反馈表单带 `deviceModel/appVersion`，后端可回看 | 保留腾讯问卷，点"反馈建议"前一键复制诊断文本（版本/渠道/机型/DB 版本/绑定态/最近崩溃摘要）；`MainActivity` 里已有诊断构建逻辑可抽出复用 | **P0** |
| 4 | **冲突课程组「记住上次选中的主课程」** | `useConflictCourseStore.ts`（组 key=课程集合，active=主课程） | 我们的重叠选择器选完即忘；用 SharedPreferences 旁路存"组指纹→主课程指纹"，200 条上限、失效自动清理 | **P0**（与 §5.1 同批） |
| 5 | **调课"旧值 → 新值"对比展示** | `ChangeDetail`：旧值删除线 + 箭头 + 新值高亮 | 课程详情已有 `adjustReason`，补"原时间→现时间"对比 | P1 |
| 6 | **课程详情：属性可复制、教室可导航、教师可查、相关考试可跳** | `CourseDetail.tsx` 四条交互 | 详情弹层加长按复制（教师/教室/QQ 群/课程号）+ 教室→高德/百度 deep link + 关联考试区块 | P1 |
| 7 | **下一节课 / 下一场考试信息卡** | `nextCourses.ts`（今日/明日/下一门） | App 内只有桌面小组件有"下一门课"；复用 `widget/NextCourseTimeline.kt` 的取数，工具页 hero 下方放一张卡 | P1 |
| 8 | **批量任务进度 + 取消** | `useBatchProcessor.ts`（进度/取消/异常收敛） | 导入/更新下载已有进度；后续评教、批量查询可复用该交互范式 | P2 |
| 9 | **页面级认证状态可见**："无账号 / 有账号未认证 / 已认证"三态 + 图标 | `auth.type.ts`、`AuthStatusSection.tsx` | 用 `JwxtSessionHealthStore`（已有 `lastOkAt/lastFailKind/route`）在「我的」页加一行"教务会话：有效/即将过期/已失效/网络异常" | P1（未排期） |

> 优先级口径：P0 = 建议随批次 A 做；P1 = 批次 B/C 内排期；P2 = 可后置。批次定义见 §8。

---

## 5. 工程层：值得移植的 5 个算法/模型（按性价比排序）

### 5.1 区间相交的课程重叠分组（修一个真实缺陷）

**现状**：我们 `WeekPagerAdapter.weekCourseGroups()` 用
`weekCourses.groupBy { Triple(dayOfWeek, startTime, endTime) }` —— 只有**起止节次完全相同**的课才会进同一组。
后果：`1-2 节` 与 `2-4 节` 这种**部分重叠**的课会画成两张互相压住的卡片，且没有 `+N` 角标，其中一张几乎点不到。

**参考做法**：`groupByTimeOverlap()` 对每门课找"已有组里是否存在相交成员"，相交则并入该组；冲突判定是
`a.begin <= b.end && b.begin <= a.end`，卡片高度取组区间 `[min(begin), max(end)]`。

**移植方案（思路重写）**：

```
输入：weekCourses（isActiveInWeek(week) && hasFixedTime）
输出：List<CourseGroup>，每组 members 按现有 courseSortKey 排序，range=[minBegin, maxEnd]

groups = []
for c in weekCourses.sortedBy { it.startTime }:
    hit = groups.firstOrNull { g -> g.members.any { it.startTime <= c.endTime && c.startTime <= it.endTime } }
    if hit != null: hit.members += c; hit.range = expand(hit.range, c)
    else: groups += Group([c], [c.startTime, c.endTime])

渲染：单成员组 = 现状；多成员组高度 = range 跨度，+N 角标/选择器沿用现有；
      两门课取色仍由主课程决定（配合 §5.3 的记忆）。
```

- 落点：`ui/adapter/WeekPagerAdapter.kt` 的 `weekCourseGroups`；建议抽成纯函数 `CourseOverlapGrouper` + JVM 单测（本项目已有测试文化）。
- 单测用例：`1-2 vs 2-4`（相交）、`1-4 vs 2-3`（包含）、`1-2 vs 3-4`（不相邻）、`1-2 vs 2-3 vs 4-5`（链式合并）。
- 注意：**小组件不要一起改**（`WeekViewWidgetProvider` 是独立的"同槽脏数据"策略，需单独评审）。
- 成本：约 1 人日（含单测）；风险中低，需回归导出图与点击热区。

### 5.2 邻接感知的批量课程配色（图着色）

**现状**：`CourseDataManager.assignColorsForBatch` = 课程名排序后 `1→9` 轮转，不考虑是否相邻。相邻两节课同色是可读性最明显的问题之一（`docs/UI-优化方案.md` 也把配色列为第一优先级）。

**参考做法**：建"课程邻接图"（同一天、时段重叠或相差 ≤1 节即相邻），按度数降序贪心着色；候选色优先"全局未用 ∩ 非邻居"，再按与邻居色的 RGB 距离取最大者；支持手动色覆盖。

**我们的改进**（比参考更进一步）：
1. 邻接判定加入**周次位图有交集**（参考明确"week 不参与判断"，会把第 1 周才有的课和第 10 周才有的课也判为相邻，浪费色板）；
2. 一次聚合课次集合，避免参考在双层循环里反复 `filter` 的 O(k²·m²)；
3. 提供"课程数 ≤9 时全不同色"的确定性单测。

- 落点：`CourseDataManager.assignColorsForBatch` 换成纯函数 `CourseColorAssigner`；`color_scheme_version` 递增触发重分配（机制已存在）。
- **发布策略**：与 `docs/UI-优化方案.md` 的课程格子配色改版**同批发布**，避免用户被连改两次颜色。
- 成本：约 1 人日；顺带做"逐课程自定义颜色"（数据位已有 `Course.color`，只缺 UI，可复用 `CellBorderColorPicker`），约 +1 人日。

### 5.3 冲突组「主课程」记忆

```
存储：SharedPreferences JSON，v1: [{ "k": "<组指纹>", "p": "<主课程指纹>", "ts": 1700... }]
组指纹 k = 组内每门课 (name|teacher|classroom) 排序后连接
读取：bind 时算 k → 查 p → 命中则把该课排到 members[0]
失效：p 查不到（课程删/改名/换学期）→ 忽略并删除；>200 条按 ts 淘汰
清理：详情弹层「恢复默认显示」+ 设置「清空重叠课程记忆」
```

- 只在同组内生效，**不动** `courseSortKey` 全局排序，避免影响总课表。
- 成本：约 0.5 人日；与 §5.1 同批做（组 key 依赖分组结果）。

### 5.4 调休/补课的"渲染期重映射"

参考项目把"调休日/补班日"做成一条映射规则，**渲染时**把补班日映射成被调休日的星期/周次（不复制课程、不改数据），并在日期栏标 `(补)/(休)`。

```
数据：ShiftRule(workDate, restDate)  语义 = restDate 当天原本的课挪到 workDate 上
渲染给定日历日 D：
    D in restDates     → 显示「休」占位，不渲染课程
    shiftMap[D] = R    → effective = (weekOf(R), isoWeekday(R))，标「补」
    否则               → effective = natural
    → 用 effective 查 weekCourses
```

- 作用面必须统一：周课表、导出图、小组件「今日/明日」三处共用同一个 `ShiftCalendar.resolve(date)`，否则会出现"App 里补课、小组件没补"。
- 与教务"调课记录"不冲突：我们的 `adjustWeeksBitmap` 只是标签，不移课。
- **风险控制**：错标比不标更糟（学生会按错日期去上课）→ 数据默认**关闭**、来源可追溯、设置页可一键关闭；先做"校历/节假日展示"（批次 A / A5），再评估自动映射（暂缓）。
- 成本：展示 1–1.5 人日；映射 2–3 人日。

### 5.5 多源时间轴（考试/节假日进周课表）——可选架构

参考项目把课程/考试/节假日/实践课/考勤统一成 `TimeScheduleItemData{data, isItemShow, isItemStack, stackRender, needShift}`，渲染层只认一种模型。这是我们"分页面展示"与它"一屏看全"的架构差距。

- 建议**先只叠"考试"**（数据已在 Room：`ExamScheduleEntity`），做成默认关闭的开关，重叠时"考试优先于课程"入栈 +N；节假日作为整日块可选。
- 落点：`WeekPagerAdapter.weekCourseGroups` 改为接收 sources；导出/小组件/详情共用。成本 3–5 人日，**产品决策先行**（见 §9）。

---

## 6. 明确不值得借鉴的清单（附理由）

| # | 参考做法 | 为什么不抄 |
|---|---|---|
| 1 | **登录/会话实现** | 无 `csrftoken`、无验证码处理、RSA 失败回退**明文**登录（`jwxt.ts:26-78`）、无被踢识别、无重试/限流。我们 `JwxtSession` 已有 csrf、RSA、验证码清身份重试、`kickout=1` 识别、三态 `probeSession`、1.2s 限流 + 指数退避、Mutex 串行、按节点 TTL 预热——**全面领先，照抄即回退** |
| 2 | **`testToken` 每次业务前探活** | 用 2021 年课表接口 POST + "响应是 object"判活，空学期/维护页都会误判；且每次请求翻倍。我们的 `doWithAuth`（业务失败→分类→重登→重试）更省更准 |
| 3 | **手写 786 行 JS RSA + 自研 DOM parser** | JDK `Cipher` 十行搞定；`shared/domParser.ts` 是全仓无引用的死代码；我们用 JSoup |
| 4 | **Canvas 导出课表** | 参考是 Canvas 重画（字体/分辨率/长图不可控，base64→相册，依赖 3 个原生插件）；我们是**导出复用屏幕同一套 View 离屏渲染** + MediaStore 免权限 + FileProvider 7 天清理——参考方案是降级 |
| 5 | **RN 小组件（1 款，`updatePeriodMillis=0`，每次全量扫课程×周次）** | 我们有 7 款 RemoteViews + 刷新链（15min/30min/午夜/课间/开机）+ 内容签名去重，全量领先 |
| 6 | **zustand + AsyncStorage 整包 JSON / zod 运行时校验 / axios 封装** | 我们 Room + schema 快照 + 迁移测试、Gson DTO + nullable + 显式丢弃 + 单测已等效；参考的 `wash*` 会静默吞掉整条数据 |
| 7 | **`createAuthCore` 通用状态机架构** | 概念干净，但服务的登录实现已过时；我们的 `JwxtAuthManager` + `JwxtSessionHealthStore` + `JwxtAuthPolicy` 覆盖更全。仅借"账号三态可见"的 UI 概念 |
| 8 | **自动评教 / 模板批量提交** | 写操作不可逆；"全部满意一键提交"违背评教本意，有诚信/合规争议；教务 HTML 一改就失效 → 只做入口 + 提醒 |
| 9 | **全校实时课表（逐班 N 次请求）** | 我们客户端有 1.2s 强制间隔 + 学校 20 节点风控现实；参考 UI 自己都在显示流量 KB。被"班级课表"覆盖 80% 场景 |
| 10 | **教学楼平面图（图放第三方图床 `file.unde.site`）** | 无自有楼层图资产；版权/托管/清晰度都不可控 → 用"地点导航"替代 |
| 11 | **校选课查漏（硬编码 2021–2025 培养方案规则）** | 每年要人工补一届；计划详情接口未实测且返回空；错误结论会误导学生 → 外链教务"学业情况/培养方案" |
| 12 | **无 cookie 同步的 App 内教务 WebView** | 用户要在 WebView 里二次登录；同账号第二会话可能把 App 会话踢掉（我们 `docs/登录状态失效规律实测.md` 已实测互踢） |
| 13 | **构建/发布链路** | Dockerfile 破损（引用不存在的 `yarn.lock`、`/app/androidv`）、release keystore 密码明文入库、无 CI、零测试 |
| 14 | **其他反例** | 生产代码留 `console.log`、`devMode` 示例数据兜底（用户会误当真实课程）、`event.ts` 明文 http 打点、硬编码魔法值（`xkkz_id` TODO、探活写死 2021、假期日期写死、考勤 AES key、`tjkbzdm=1`"不确定但得有"） |

---

## 7. 我们比参考项目做得好的地方（保持，不要退）

1. **会话失效治理有实测依据**：`docs/登录状态失效规律实测.md`（20 节点/route/TTL/互踢）+ `docs/登录态与重登录机制改造.md`；参考项目零研究。
2. **客户端级能力**：三态探测、`KickedOutException`、验证码保护、限流退避、持久 CookieJar、`probeSession` 语义与文档一致。
3. **App 认证层**：`authMutex` 串行、`doWithAuth` 全路径兜底、重登前清身份换节点、坏节点重掷、凭据失败 30min 冷却、改密先清身份。
4. **调课精确到课次**：按"现星期+现节次+周次交集"匹配到具体行/周并落库原因；参考只有通知文本，课表无调课标记。
5. **导入原子性**：同事务先删后插；参考是 AsyncStorage 整包 JSON。
6. **解析稳健性 + 测试**：`GradeDetailParser`（总评 vs 总评成绩、达标线、POST→GET 回退）、`ScheduleAdjustmentParser`、周次位图、占位值清理，配套 30+ 例测试。
7. **错误分类文案**：被踢/过期/凭据/验证码/网络 + 恢复过程提示；参考基本一句"请检查账号密码或网络"。
8. **产品化配套**：自建更新服务/双渠道/Beta 链路/7 款小组件/导出/动效/主题/诊断日志——参考是纯功能堆叠。
9. **接口文档习惯**：`docs/api.md` 明确标注"实测/未实测/权限不可用"，不把未验证能力当可用。

---

## 8. 落地路线图

> 成本口径：1 人日 = 1 名熟悉本项目的 Android 开发 8h，含自测不含发版。所有批次 A/B/C 项**均不新增 Room 字段、不触发数据库迁移**（旁路数据用 SharedPreferences / assets）。

### 批次 A：工具页与数据正确性（约 7.5–9 人日，建议下个版本）

| 项 | 内容 | 成本 | 来源 |
|---|---|---|---|
| A1 | **工具页 IA 清理**：删 3 个占位（食堂/番茄钟/笔记）、图书馆/校园卡改外链、教室查询→空闲教室、校园地图→校园地点 | 0.5 | 参考"注释掉做不了的入口" + 我们 `docs/UI-优化方案.md` 已点名 |
| A2 | **帮助与反馈闭环**：`使用教程.md` → 内置教程页 + 5 个关键页 `?`；反馈前"一键复制诊断信息" | 1.5 | 参考 `HelpButton/toolDocs` + 反馈上下文 |
| A3 | **空闲教室查询**：先抓包补 `ClassroomModule.search` 的周次/星期/节次参数，再做筛选页（周次/星期/节次/教学楼 + 分页 + 四态） | 2–3 | 自家客户端（参考没做） |
| A4 | **冲突课程分组修正（区间相交）+ 主课程记忆** | 1–1.5 | 参考 `groupByTimeOverlap` / `useConflictCourseStore` |
| A5 | **校历 / 节假日数据驱动**：assets `calendar.json`（节假日 + 补班），替换 `HolidayManager` 的"1/21–2/20 都是春节"近似算法；课表对节假日打标 | 1.5 | 参考节假日页 + `useShift`（映射单列"暂缓"） |
| A6 | **导入空结果保护**：接口成功但列表为空时，若本地已有数据则不覆盖，提示"教务未返回数据" | 0.5 | 参考 `safeParse` 失败不落库（我们三处导入服务现在会清空本地） |
| A7 | **GPA 一键计算改全量成绩单**：`GradeModule.all()` 单请求替代逐学期 N 次 | 0.5 | 自家客户端 |

> 合计约 7.5–9 人日；做完后**工具页 0 个"功能开发中"**，且消除"课表被一次空响应清空""冲突课互相遮挡"两个真实缺陷。

### 批次 B：产品增强（约 7.5–10 人日，1 个版本内）

| 项 | 内容 | 成本 |
|---|---|---|
| B1 | **邻接感知配色 + 逐课程自定义颜色**（与 UI 方案 §4.1 配色改版同批发布） | 2–2.5 |
| B2 | **下一节课 / 下一场考试信息卡**（复用 `NextCourseTimeline` 取数）+ **课程详情关联考试** | 2 |
| B3 | **选课核对页**（`SelectionModule` 只读：已选课程/未确认学分/是否确认/未出成绩） | 2 |
| B4 | **调课通知中心**（`index_cxDbsy` 先抓包实测；未读角标 + 列表，原文完整展示） | 1–2 |
| B5 | **本周调课聚合**（纯本地 `adjustWeeksBitmap/adjustReason`，零新接口） | 0.5–1 |

### 批次 C：教务增量与本地增强（约 8.5–10 人日，按需拆）

| 项 | 内容 | 成本 |
|---|---|---|
| C1 | **班级课表（本班版优先）**：复用导入时已拉的 `classDetail`；任意班级需补字典接口 | 2–3 |
| C2 | **校园地点导航**：地点库（裁剪参考 537 行为西大常用 60–120 个，**自行核对**）+ 高德/百度 deep link + 课程详情"去教室" | 2 |
| C3 | **线上上课地址/群号**（`OnlineLearningModule`） | 1.5 |
| C4 | **教师信息**（prof.gxu.edu.cn 公开接口，课程详情点教师名 → sheet；无 SLA，只展示公开字段） | 2 |
| C5 | **CET 等级考试**（`ProfileModule.exams()`） | 1 |

### 暂缓 / 需产品决策（不建议先做）

| 项 | 结论 |
|---|---|
| 调休日期映射（默认关闭） | 2–3 人日，需产品评审（错标比不标更糟），先只做校历展示（A5） |
| 多源时间轴（考试进周课表） | 3–5 人日，改渲染/导出/小组件/详情四条链路，独立迭代 + 开关兜底 |
| 当前节次高亮 | 1 人日，须守性能红线（仅前台、仅当前周、跨节次才更新） |
| 考勤系统 | 先外链 + 教程；立项前先评估第三方验证码/AES 密钥/接口稳定性 |
| 评教 | 只做"入口 + 截止提醒 + 教程"，不做自动填/批量提交 |
| 自建反馈后台 | 可选：`GxuScheduleWebsite`（Go 服务）加 `/feedback`，但问卷够用可长期不做 |

---

> **第二轮打磨（2026-12-02 晚，按真机反馈）**：
> 空闲教室页重做为「按周次 + 星期 + 节次查真正空闲的教室」（教务 `jyfs=0` 的 `zcd/xqj/jcd` 位掩码，
> 真实账号实测 第13周周三 3-4 节 = 1394 间、加教学楼筛选 = 22 间），教学楼改为可搜索弹窗；
> 删除「可借用/不可借用」语义错误的展示；班级课表、选课核对、线上上课入口暂时关闭，等级考试保留。
>
> **第三轮打磨（2026-12-02 深夜，时间段查询 + 查教室）**：
> 调研并验证教务 `jyfs=1` 的「按时间段」查询（`qssj/jssj`=日期，`qssd/jssd`=起止时间），
> 实测与节次模式等价（`2026-12-02 14:00-15:30` = 第13周周三 5-6 节 = 1445 间；`09:50-11:45` = 3-4 节 = 1394 间），
> 页面新增「按节次 / 按时间段」切换（时间段用 MaterialTimePicker 选任意起止时间）；
> 周次↔日期换算改用教务 `cdjy_cxDateInforma.html` 一次拉全学期日期（更准、含节假日）；
> 新增「查具体教室是否空闲」：`cdmc` 过滤 + 教室目录二次判断，区分「被占用」和「教室名不存在」；
> 修复教学楼搜索弹窗输入法问题（自动聚焦+弹键盘、ADJUST_RESIZE 保证弹窗在键盘上方、过滤不再重建视图）。
>
> **第四轮打磨（2026-12-02 深夜，交互细节）**：
> 周次字段左右箭头一键切上一周/下一周；按时间段模式加「上午/下午/晚上/全天」快捷预设；
> 查询后修改条件时，结果列表淡出并提示「查询条件已变更，点查询刷新」；
> 结果全部加载完成时页脚显示「已显示全部 N 间」；深色模式检查通过。
>
> **第五轮打磨（2026-12-03，按真机反馈）**：
> 进入空闲教室页不再自动查询（先选条件再点查询）；教学楼选择弹窗不再自动弹键盘
> （用户常常只是选一项，且自动 `showSoftInput` 在弹窗窗口未就绪时会触发部分输入法进入
> 悬浮键盘状态、键盘点不动），改为用户点搜索框时才正常唤起输入法；
> 键盘弹起时弹窗仍会被抬到键盘上方、列表自动压缩到可放下。
>
> **第六轮打磨（2026-12-03，教学楼选择改独立页）**：
> 部分机型上自定义 Dialog 里的搜索框「键盘弹出但点不动」，改成独立 Activity「选择教学楼」页
> （输入法走系统标准流程，与页面内「查具体教室」输入框一致），进入页面不自动弹键盘、
> 直接点选返回，想搜索再点顶部搜索框；并在所有输入框上关闭 `autoHandwritingEnabled`
> （API 34+ 的触控笔自动手写会把手写工具条当成键盘弹出、看起来「键盘点不动」），
> 已在模拟器上用真实触摸点按键盘按键验证可输入。
>
> **第七轮打磨（2026-12-03，绩点页收尾）**：
> 绩点「计算」早已改成一次请求拉全量成绩，页面还留着按学期推进的线性进度条（0/1 的假进度），
> 已移除进度条，只保留按钮内转圈 + 状态文案（错误信息仍显示在同一位置）。
>
> **落地状态（2026-12-02）**：①「自家客户端已有、App 未接」的 6 项已全部落地 ——
> 空闲教室（A3）、班级课表（C1）、选课核对（B3）、GPA 改为一次拉全量成绩（A7）、
> 线上上课（C3）、等级考试 CET（C5）；入口在工具页「学业服务 / 教务查询」分组，
> 并已通过 `assembleDebug`、169 个 JVM 单测与 API 35 模拟器真机（真实教务账号）冒烟。
> 其余批次（A1/A2/A4/A5/A6、B1/B2/B4/B5、C2/C4 等）尚未开始。

---

## 9. 需要拍板的 5 件事

1. **是否接受"工具页减 3 项、2 项改外链"**——这是把工具页从"功能清单"变成"课表配套服务"的关键，但会减少"看起来的功能数"；建议接受，并用空闲教室/校历/信息卡补感知。
2. **空闲教室需要一次真实教务会话抓包**：`docs/api.md §7.1` 没有记录周次/星期参数（可能在 `sjfw` 或页面日历控件里），不确认会把"全部教室"误当"空闲教室"。
3. **调休数据来源**：本地 assets 人工年度维护（离线可靠、每年要人更新）vs 现有更新服务下发（可远程修数据、多一个运维面）。建议先 assets，观察一学期。
4. **第三方接口是否接**：`prof.gxu.edu.cn`（无鉴权但无 SLA）、考勤系统（验证码 + 硬编码密钥）——建议前者可接、后者暂缓。
5. **配色改版是否与 `docs/UI-优化方案.md §4.1` 同批**：建议同批，避免用户被连改两次颜色。

---

## 10. 附录：证据索引

**参考项目关键位置**（分析时克隆到 `/tmp/GxuToolboxApp` 的工作副本，main @ `4b4a721`；路径为仓库内相对路径）
- 工具页/路由：`src/screens/tool/ToolboxIndex.tsx`、`src/route/screens/ToolboxStack.tsx`
- 帮助体系：`src/components/header/HelpButton.tsx`、`src/components/header/toolDocs.ts`
- 冲突分组/记忆：`src/components/tool/infoQuery/courseSchedule/TimeSchedule.tsx`、`src/features/courseSchedule/stores/useConflictCourseStore.ts`
- 配色算法：`src/features/courseSchedule/utils/colorPalette.ts`
- 调休映射：`src/features/courseSchedule/hooks/detail/useShift.ts`、`TimeSchedule.tsx`
- 教务通知：`src/js/jw/jwxt.ts`（`getReschedulingNews`）、`src/features/notification/**`
- 评教：`src/features/evaluation/**`（api/parser/reqBuilder/useBatchProcessor）
- 考勤：`src/core/auth/attendance/**`、`src/features/attendance/api/index.ts`
- 教师信息：`src/js/info/teacherInfo.ts`、`src/screens/tool/other/teacherInfo/**`
- CAS：`src/js/auth/auth.ts`
- 多源时间轴：`src/features/courseSchedule/type/schedule.ts`、`hooks/detail/use{Exam,Holiday,PhyExp,Practice}.ts`
- 小组件：`src/widget/**`；更新：`src/components/UpdateCard.tsx`；反馈：`src/features/feedback/**`

**本项目关键落点**
- 工具页：`ui/screen/tools/{ToolsFragment,ToolsUiModel}.kt`、`res/values/strings.xml`
- 课表渲染/分组：`ui/adapter/WeekPagerAdapter.kt`、`ui/widget/OverlapBadgeView.kt`、`ui/screen/export/**`
- 配色：`service/CourseDataManager.kt`、`ui/theme/{M3Palettes,ThemeManager}.kt`
- 教务客户端：`gxuJwxtJavaClient/src/main/java/com/gxu/jwxt/**`、`gxuJwxtJavaClient/docs/api.md`
- App 教务服务：`service/{JwxtAuthManager,JwxtImportService,GradeImportService,ExamScheduleImportService,HolidayManager}.kt`
- 帮助/反馈/诊断：根 `使用教程.md`、`ui/screen/profile/ProfileFragment.kt`、`MainActivity.kt`、`service/CrashLogger.kt`
- 小组件取数：`widget/NextCourseTimeline.kt`、`widget/ScheduleWidgetUpdateService.kt`
- 既有设计文档：`docs/UI-优化方案.md`、`docs/性能优化.md`、`docs/动效优化方案.md`、`docs/登录态与重登录机制改造.md`

**本次分析的复核记录**
- 仓库 `git status` 全程干净，未修改任何项目文件；
- 参考仓库只读分析，未复制源码（且其无 LICENSE，后续若有人想搬代码必须先做许可证审查）；
- 行号与结论均来自本工作区实际代码阅读；任务描述与事实不符处已校正（参考项目**没有**空教室；其"选课"只到只读浏览）。

---

> **一句话收尾**：参考项目值得学的是"**把课表当可配置数据模型**"的产品化细节（冲突记忆、邻接配色、区间重叠、帮助/反馈上下文、调休映射、多源时间轴）；
> 不值得学的是它的渲染/导出/小组件/构建实现。我们方向正确，收益最大的动作是：**批次 A 的 7 件事 + B1 邻接感知配色**。
