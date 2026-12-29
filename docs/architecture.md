# 架构与重构记录

[文档索引](README.md) · [本地开发](development.md)

## 当前实现与维护约定

平台是单实例模块化单体。Spring Security 管理接口权限；业务数据和持久任务以 MySQL 为准，Flyway 管理结构。Redis 只作可选缓存，RabbitMQ 只用于周报消息，不处理打卡。以下早期阶段记录用于追溯设计演进。

- **后台任务**：TaskCenter 管理调度与手动触发，TaskRunLog 负责进程内互斥和运行历史。题库冷启动和定时、手动同步共用 ProblemPoolService；比赛归档的自动和手动入口共用 ContestArchiveJob。审计记录 HTTP 结果，最终执行结果看任务日志。
- **平台数据**：三类后台刷新共用 RefreshGate，各自保留执行器与失败冷却策略。前端 pollSnapshot 只负责有限次数的资料轮询；系统监控和后台任务按各自生命周期刷新。
- **管理界面**：导航、标题和分组由 [adminSections.js](../frontend/src/components/admin/adminSections.js) 定义。新增页面还需配置路由和服务端权限，隐藏菜单不是权限校验。
- **监控**：OperationsMetrics 在本地读取线程池和数据库聚合，不触发外部平台同步，也不读取任务参数或审计正文。详见[监控说明](monitoring.md)。

## 重构前基线

- 日期：2026-10-25。
- 稳定提交：`e5f22f024383ba54a00bf85b344d9f8d6b85bf10`，分支 `mty-dev`。
- 本地附注标签：`pre-architecture-refactor-20261025`，指向该提交。重构开始前已跟踪文件无未提交修改；私人笔记不纳入本轮。
- 第一、二阶段提交检查点：`587b40f3d08ead309c3e3a213d4120bb0c3fa358`。后续阶段在该提交之上继续。
- 标签记录的是源码，不包含数据库、生产环境变量、Nginx 配置或服务器运行产物。推送时保留该回退标签，远程状态可用 `git ls-remote origin refs/tags/pre-architecture-refactor-20261025` 核对。

基线验证：前端测试及后端 verify 通过；后端真实外站与 MySQL 专项测试默认跳过，不能把 H2 回归当作生产环境验收。

## 设计边界

早期重构采用单实例、模块化单体，当时未增加微服务、消息队列或新的前端状态库。前四阶段重构不改变路由、响应字段、权限、登录有效期、积分算法、最近 30 条提交校验、页面布局或数据库结构。该阶段已有进程内缓存、限速和有界后台队列保持原样；之后的读取缓存/索引调整见 [2026-10-27 性能记录](performance.md)。

### 前端

```text
pages / components       页面、交互与展示
        ↓
hooks                    页面数据生命周期、轮询与取消后的结果隔离
        ↓
api                      按功能组织请求，复用现有 http 认证刷新机制
        ↓
后端接口

utils                    纯表单与展示规则，不反向依赖页面或请求层
```

- 唯一入口仍是 `main.jsx → App.jsx`，路由懒加载不变。移除未接入入口的 `views/HomeView.jsx`、`views/MainView.jsx` 和旧 `styles.css`；不是删除当前页面。
- `api/user.js` 只管注册、用户资料和站内热力图；`api/accountBinding.js` 管四平台绑定，`api/platformOverview.js` 管平台概览及 CF 详情，`api/practice.js` 管自主练习，`api/dailyProblem.js` 管每日题与异步校验。
- 绑定组件经 API 模块请求，不直接使用 Axios/底层 http；保留原有错误响应语义、认证头、超时和 AbortSignal。
- 首页请求、初始化题库轮询、错误与重试状态由 `useHomeOverview` 管理；`HomePage` 保留原 JSX 和布局。
- 移除未使用的第二套 `refreshTokens` 函数。会话刷新仍由 `http.js` 合并并发请求，不能在业务组件中重复实现。
- 架构测试从实际入口检查 JS 模块可达性，并防止 UI 绕过 API 层、底层反向引用 UI。

### 后端

```text
UserController → UserService → UserServiceImpl → UserRepository
  注册 / 资料 / 用户查询与管理

ContestAccountBindingController → service.binding.ContestAccountBindingService
                               → UserRepository + CF / AtCoder 客户端 + TimeProvider
  保留 CF CE 提交验证与 AtCoder Affiliation 验证

PlatformBindingController → PlatformBindingService
                          → PlatformBindingRepository + PublicProfileVerifier
  保留洛谷 / Nowcoder 简介验证及事务边界
```

- 站内用户服务不再注入外站客户端或绑定计时器，避免普通资料流程与外部验证耦合。
- 四条 CF / AtCoder 绑定路由从用户控制器移至专用控制器；地址、DTO、校验顺序和“仅本人操作，管理员也不例外”的规则不变。
- 原绑定测试随职责迁移，并补充过期、外站失败、账号占用、角色边界和 HTTP 兼容测试；移除没有调用方的旧资料补全方法。
- 不为每个类创建多余接口，不把不同验证协议强行合并成一个抽象。已有 Repository、用例接口和事务机制继续复用。

## 第二阶段：共享题库与自主练习

```text
DailyProblemController → DailyProblemServiceImpl → DailyProblemRepository
  每日题生成 / 重抽 / 校验                         题位 / 历史 / 打卡
                         ↓
                  ProblemCatalogRepository ← ProblemPoolService ← CF 客户端
                         ↑                    启动、定时、空题库同步
PracticeController → PracticeService → PracticeDrawRepository
  自主抽题 / 标签 / 个人记录              已抽题目快照
```

- `ProblemCatalogRepository` 接管原题库 upsert、随机筛选和标签缓存，原 SQL 和缓存失效机制不变；每日题的历史排重查询也保留原口径。
- `ProblemPoolService` 接管应用就绪同步、原定时同步及空题库后台同步；仍以单个 AtomicBoolean 闸门防止重复任务。启动开关、cron 配置键、默认值及空题库 503 均不变，不增设一套练习同步任务。
- `PracticeService` 只负责练习筛选、保存、历史和删除；练习记录独立持久化为快照，不随题库刷新变化，不参与每日计分。
- 四条练习路由地址、可选请求体、字段和失败状态不变；省略上下限仍使用原配置的 1200～2000，标签保持归一化、去重及 AND 匹配，历史 limit 仍收敛到 1～100。
- 删除练习记录仍同时匹配记录 ID 和当前用户 ID；管理员也不能删除他人记录。每日题生成锁、重抽失效顺序和 `DailyCheckInRecorder` 的积分事务不动。
- 合并两份内容完全相同的打卡 RowMapper，整理每日题位映射的缩进和类型导入；不删除旧每日题表兼容路径和历史数据。
- 第一、二阶段完成后保存为独立本地提交检查点。阶段二开始前另在本地工作目录保存了 11 个将修改文件的副本；它不是 Git 标签，也不包含后来新增的类。原稳定标签仍代表整轮大重构之前的状态，不能把它当作阶段二完成后的检查点。

## 第三阶段：导出与题单页面

```text
TrainingExcelExportService
    ├─ TrainingExportDataLoader → 本地仓储 + 原有 CF 历史准备
    │       ↓
    │  TrainingExportData（只读列表 + 最小成员快照）
    └─ TrainingWorkbookWriter → TrainingWorkbookStyles → XLSX

ProblemListsPage → useProblemLists → api/problemList
       ├─ ProblemListSidebar
       ├─ ProblemListDetails
       └─ ProblemListDialogs（保留 Radix、焦点和表单）
```

- 导出的范围、查询顺序、CF 历史准备时机、文件名、工作表顺序、列名、格式和超链接不变。协调服务继续返回原 `ExportResult`，控制器鉴权和下载响应不改。
- 数据准备后只向渲染层传递所需成员字段，不传密码、Token、头像和可变 User 实体；每次渲染单独创建并关闭 Workbook、输出流和样式。
- 不引入新依赖、重复接口或持久化表；仍是 XSSFWorkbook 内存导出，不声称本轮解决了全历史大文件的内存容量问题。
- 题单渲染组件不再直接调用 API。`useProblemLists` 集中管理列表、详情、编辑状态和保存流程；共享页和个人页统一按题单所有权控制编辑，收藏与完成标记按登录账号隔离。
- 个人/共享路由复用时会重新加载并清理旧状态；请求序号和范围令牌防止迟到响应更新新页面。离开页面不会撤销后端已经受理的保存，只隔离其前端响应。
- CSS、布局、可见文案与表单字段不改；保留弹窗焦点圈定、Escape 关闭和返回触发控件的逻辑，错误提示的关闭图标增加可访问名称。

## 回退办法

可先核对基线和改动范围：

```bash
git rev-parse pre-architecture-refactor-20261025^{commit}
git diff --stat pre-architecture-refactor-20261025
git log --oneline pre-architecture-refactor-20261025..HEAD
# 只检查第三阶段（仍需另外查看未跟踪的新文件）
git diff --stat 587b40f
```

- **尚未提交**：先保存本轮差异和新增文件，再针对本轮文件恢复到基线。不要使用全仓库硬重置，也不要覆盖私人笔记或其他未关联的修改。
- **已经提交/推送**：先确认本轮实际提交列表，再用 `git revert` 生成反向提交；不要强制推送或撤销后来无关的工作。
- **已经部署**：以标签对应代码重新构建前后端，并按现有发布流程安装，或使用发布脚本保留的运行产物。本轮无数据库迁移，不需要为源码回退删除或还原业务数据；生产配置仍单独保管。

## 第一阶段验证

2026-10-25 本地结果：

- `npm test`：92 项通过；`npm run build`：生产构建通过。
- `mvn --batch-mode verify`：151 项测试，147 项通过、4 项专项测试跳过，打包成功。
- 浏览器模拟数据回归：9 个内部页面 × 6 种窗口尺寸，共 54 组通过；额外检查首页自然对齐、多平台概览、登录/注册表单及减少动态效果。
- 交互回归覆盖：首页失败重试、离页后迟到响应隔离、题库初始化结束后停止轮询，以及四平台绑定开始/完成请求和成功状态。

浏览器检查使用本地模拟数据，不会修改生产账号或调用真实外站进行绑定。标准测试命令可在项目内重复运行；真实外部平台、MySQL 与服务器发布仍需部署环境单独验收。

## 第二阶段验证

- 保留此前测试并新增 24 项后端测试：共 175 项，171 项通过，4 项专项测试跳过。
- `mvn --batch-mode clean verify` 打包通过；前端 92 项测试与生产构建再次通过。拆分前后的 33 段 SQL 文本逐项一致，配置与表结构未修改。
- 新增覆盖：40 个并发空题库请求与定时任务共享同步闸门、失败后再同步、空上游不覆盖题库、练习标签归一化、默认范围、错误条件与历史字段、真实仓储的用户隔离。
- Spring Boot + MockMvc + H2 集成测试覆盖四条练习路由的鉴权、完整抽题/查询/删除流程，以及超级管理员操作他人记录时仍被隔离。
- 每日题回归保留 Easy → Hard 差额计分；新增只补缺失题位、不重新抽已有题、Hard 重抽先失效再插入的检查。
- 本阶段前端实现和数据库结构未修改；H2 集成测试不代表已在真实 MySQL 或生产服务器完成验收。

## 第三阶段验证

- `mvn --batch-mode clean verify` 通过；后端共 185 项测试，181 项通过、4 项专项测试跳过。前端 101 项测试及生产构建通过。
- 导出兼容测试先在拆分前运行，再在拆分后运行，覆盖 21 种范围/工作表组合、查询条件、汇总计数与去重天数、超长提交 ID、字符串而非公式、超链接、冻结行及格式。原实现的 134 个字符串常量在拆分后逐项一致。
- 另验证只读成员快照、同一渲染器的并发工作簿隔离，以及管理员下载权限、XLSX 类型、文件名与长度响应头；没有放宽导出权限。
- 题单新增 8 条 API 契约检查和展示/状态层边界检查。浏览器覆盖普通用户/管理员 × 桌面/手机的公共投稿、只读分享、私人题单、失败重试、创建/编辑/删除、键盘焦点与慢请求隔离。
- 保存并对比 20 张拆分前后截图（颜色通道舍入容差 2/255），未发现可见布局变化；9 个内部页面 × 6 种尺寸共 54 组回归通过。
- 浏览器使用本地模拟数据，未对生产账号、真实外部平台或数据库执行写入。本轮不替代真实 MySQL、目标服务器压测与部署验收。

## 第四阶段：CSS 整理与隔离 MySQL 回归（2026-10-26）

- 全局 `index.css` 改为导入入口，原连续区段按职责拆到 13 个 `styles/*.css` 模块。保留 Tailwind 配置、无层级规则、响应式与字号覆盖的顺序；页面/组件 CSS 加载方式不动。
- 拆分前后 8 份生产 CSS 资产的语法树比对一致：1348 条规则、3674 条声明及其顺序不变；只忽略注释与来源位置，不放宽选择器或值检查。
- 前端 103 项测试、构建、54 组内部页面/尺寸检查、14 组登录/注册检查，以及 20 张题单对照与编辑交互检查通过。
- 新增 Windows 隔离 MySQL 回归脚本及仅在测试 classpath 生效的 profile/目标校验。使用随机端口、新临时目录和随机测试库，账号不具备其他库权限；不连接现有服务/开发库/生产库。
- 本机 MySQL 8.0.19 首轮回归发现导出计算列 score 实际返回 Long，直接强转 Integer 会失败。历史查询存在同类风险，两处改为 JDBC 明确的 Integer/Long 读取，保留未完成空值与长提交 ID；没有改 SQL 或计分规则。
- 新增新题位/旧单题历史与导出用例。真实 MySQL 模式最终 191 项测试：187 项通过、4 项外站专项跳过，verify 通过；默认 H2 再运行 191 项：186 项通过、5 项跳过（额外跳过 MySQL 身份检查），verify 通过。
- MySQL 模式的 Spring 集成测试使用真实 MySQL，显式独立建 H2 的单元用例仍用 H2。并发记账测试验证正确性，不代表已做 40 人场景压测。
- 成功实例已关闭并清理生成的数据；失败运行的诊断目录保留，不自动删除。复跑说明与报告路径见开发指南；报告在 target 下，不纳入源码提交。

## 第五阶段：每日题生成、读取与校验

- `DailyProblemGenerator` 统一执行定时生成、缺档补齐和管理员重抽，共用一个单实例生成锁。旧版单题以 daily 题位兼容；管理员重新生成时，删除旧题与写入替代题在同一事务内。
- `DailyProblemServiceImpl` 负责今日题、历史、首页和管理入口。三档已有时，今日题读取为一次有效题位、一次当天状态、一次按用户和日期批量读取题目得分。仅按有效题目的键判断完成，不把零分当成未提交，也不根据日最高分推断完成档位。
- `DailyCheckInJobService` 直接调用 `DailySubmissionVerifier`。当日校验可补齐缺档；跨日恢复和补交只读目标日已发布题目，有有效题位时不再匹配旧单题。外站校验在记账事务外完成，只有提交结果时才执行 `DailyCheckInRecorder` 的本地写入。
- 继续使用 Flyway V2 的任务表，不引入新表或修改 HTTP 接口。补交不加分，正常打卡只增加当日最高分差额。

## 中间件第六阶段：Spring Security

- `ApiSecurityConfig` 保护 /api/**。使用原有不透明令牌，不引入外部身份服务或 JWT。保留 BCrypt、MySQL 双令牌轮换和注销逻辑；不使用 HTTP Session 登录，也不从 Cookie、表单或 URL 读取访问令牌。
- `WebConfig` 的 CORS 白名单在认证前处理预检。仅此请求头认证的 API 链停用 CSRF；将来如引入 Cookie 登录，需要重新配置 CSRF 防护。
- 新增管理员接口应置于 /api/admin/ 下；系统监控、修改角色和重置密码须在通用管理员规则前声明为超级管理员专属。超级管理员同时拥有管理员权限。成员身份（如现役）不是角色。资料、绑定、任务等对象归属仍由控制器和服务核对。
- `ApiSecurityIntegrationTest` 覆盖注册、登录、刷新、旧令牌失效、退出、角色实时变更、跨域预检与拒绝响应。独立控制器单测使用测试上下文，不替代完整过滤链测试。

## 后续拆分顺序

前四阶段先解决已确认的死代码和清晰的职责混合，不以改目录名代替解耦。后续重点为：

1. 在真实数据规模下评估导出内存和查询耗时，再决定是否需要流式或异步导出，而不是只为拆文件更换输出机制。
2. 新增样式继续遵守当前导入顺序和多尺寸回归约束；看似重复的选择器不一定可以直接删除。
3. 本地 MySQL 回归已完成；仍需目标服务器自身版本/配置验证、约 40 人使用场景压测，以及发布、备份恢复和回退演练。

测试、构建和本地模拟页面不替代真实服务器、真实 MySQL、外部平台和发布演练。
