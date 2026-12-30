# WHUT-ACM 训练平台

武汉理工大学 ACM 协会的校内训练平台，用于日常刷题、比赛跟踪与现役队员训练管理。

[访问训练平台](https://whutacm-training.top/) · [本地开发](docs/development.md) · [生产部署](docs/deployment.md) · [全部文档](docs/README.md)

开发与发布分支：`mty-dev`。

## 核心功能

- 每日一题：Easy（800～1400）/ Mid（1500～1900）/ Hard（2000～2500）三档，校验绑定的 Codeforces 账号提交。所有登录成员均可在近 30 天记录中补交往日未完成的题目，补交计入考勤但不加分。
- 自主练习与题单：按难度和标签抽题，管理个人题单；支持成员题单审核发布、官方题单、收藏与个人进度。
- 补题计划：个人待补题清单，手动完成与撤销、备注编辑，并可收藏到题单。
- 个人数据：绑定 Codeforces、AtCoder、洛谷、牛客，查看四站合并的训练热力图，按平台查看 Rating 走势、题目标签或难度分布。
- 近期比赛：聚合四站公开赛程，保留近 14 天已结束的比赛。可查看 Codeforces 和 AtCoder 的本站成员榜单，并将这两站及牛客的比赛题目一键加入补题计划。
- 校内训练赛：集中展示邀请链接、比赛入口、Codeforces 原榜单、本站成绩与赛后题解。管理员可发布比赛、同步成绩、核对现役队员参赛情况并上传题解。
- 个人训练小结：「我的周训练」按周对比 CF 做题量、难度和活跃天数，查看 CF、AtCoder 公开比赛记录，未通过的 CF 题可直接加入补题计划。仅供本人复盘，不影响考核或积分。
- 周训练记录：一周内每天至少完成一道每日题即自动达标，支持历史查询和特殊情况说明。AtCoder ABC 统计默认关闭，开启后仅供参考。
- 管理后台：维护成员资料、查看平台绑定状态、审核成员题单与情况说明。训练看板支持导出 Excel 和含七天打卡和成员训练小结的 PNG 长图，长图默认隐藏真实姓名。

具体积分规则、ABC 要求和角色权限见 [功能与权限说明](docs/features.md)。

## 管理后台

管理员从侧栏进入下列模块。**现役身份用于训练统计，不授予管理权限。**

| 入口 | 用途 |
| --- | --- |
| 训练看板 | 查询周统计、审核情况说明、查看每日趋势、配置 ABC 统计 |
| 训练赛管理 | 发布校内训练赛、同步成绩、核对参赛情况、管理赛后题解 |
| 内容管理 | 维护每日一题、审核成员题单、手动同步近期比赛。自动归档期间不能重复启动同步 |
| 用户管理 | 维护姓名、学院、班级和现役身份，核对四站绑定。角色和密码操作仅限超级管理员 |
| 系统运维（仅超级管理员） | 从系统监控进入任务中心或操作审计，核对后台任务结果与管理操作记录 |

## 技术栈

| 层次 | 技术 |
| --- | --- |
| 前端 | React 18、Vite 8、React Router 7、Tailwind CSS 4、Radix UI |
| 后端 | Spring Boot 3.3.5、Spring Security、JdbcTemplate、Maven |
| 数据存储 | MySQL 8、Flyway；保存业务数据、平台快照、打卡任务、任务运行记录和管理审计 |
| 缓存与容错 | Caffeine、Redis（可选，Jedis 客户端）、Resilience4j |
| 系统监控 | Actuator、Micrometer、宿主机只读快照，可选 Prometheus 历史趋势与 Grafana |
| 周报消息 | [RabbitMQ](docs/messaging.md)（可选），超级管理员预览和手动入队，未启用群发 |
| 生产运行 | Nginx、systemd；Spring Boot 支持 Docker 单实例运行，保留原生 Java 回退路径 |

## 后台任务、缓存与监控

当前采用单后端实例部署。**本地开发无需安装 Redis 或 RabbitMQ**，MySQL 仍是业务数据源。

| 场景 | 处理方式 |
| --- | --- |
| 打卡与补交 | MySQL 持久化校验任务，支持重试与重启恢复。成功结果与打卡、积分在同一事务提交。 |
| 任务中心 | 统一查看每日题补齐、题库同步、比赛归档、周训练名册和 ABC 统计。每项展示最近 10 次执行；同一任务在单实例内互斥。 |
| 首页和个人资料 | Caffeine 缓存首页概览与 Codeforces 资料；资料过期时可先返回已有快照，再后台刷新。同一数据源的重复刷新会合并，失败后短暂等待再试。 |
| 训练排行榜 | 首页前 10 名和完整榜单前 10 页（每页 50 人）先查进程内缓存，再查可选的 Redis，最后查 MySQL。积分或成员资料变更时切换缓存版本；Redis 异常时自动回退。 |
| 赛程同步 | 四个平台独立处理抓取失败。单站连续异常时暂停该站请求，保留已有快照，不影响其他站点或打卡校验。 |

**排查同步问题**：在「系统运维 → 系统监控」查看近 24 小时的任务结果和管理操作，点击摘要进入明细。操作审计说明请求是否被受理，任务中心才显示执行是否成功、部分完成或中断。手动更新近期比赛统一从「内容管理 → 比赛同步」进入。

实时面板默认每 15 秒刷新，展示 CPU、内存、磁盘、JVM、数据库、业务请求、后台线程池、队列、赛程和缓存。宿主机快照过期时，不将缺失的 MySQL 性能或 RabbitMQ 队列数据当作零。详见[监控说明](docs/monitoring.md)和[指标口径](docs/performance.md)。

## 项目结构

```text
backend/                  后端接口、业务服务、数据访问与测试
frontend/                 前端页面、组件与接口请求
deploy/                   发布脚本、容器运行配置、Nginx、systemd 和中间件配置
docs/                     功能、开发、部署、迁移与运维文档
.github/workflows/ci.yml   持续集成检查
```

## 快速开始

准备 Java 21、Maven、Node.js 22（至少 22.12）和 MySQL 8，按[本地开发指南](docs/development.md) 配置数据库连接。

获取项目并启动后端：

```bash
git clone --branch mty-dev https://github.com/Personaowl/WHUTACM-Training.git
cd WHUTACM-Training
mvn -f backend/pom.xml spring-boot:run
```

另开终端，在项目根目录启动前端：

```bash
cd frontend
npm ci
npm run dev
```

前端默认地址为 `http://localhost:5173`，后端为 `http://localhost:8080`。本地账号、环境变量、竞赛账号绑定及验证构建步骤均见开发指南。生产部署不要沿用开发凭据。

## 本地验证

安装前端依赖后，在仓库根目录执行：

```bash
mvn -B -ntp -f backend/pom.xml clean verify
npm --prefix frontend test
npm --prefix frontend run build
```

后端默认使用隔离测试库；真实 MySQL 和外站专项检查需另外启用。应用启动时由 Flyway 管理表结构，已有库升级前请先备份并核对[基线要求](docs/db-design.md)。

## 发布与验收

首次部署请按[生产部署指南](docs/deployment.md)配置 Nginx、systemd 和 MySQL。如需启用 Redis，请先阅读[配置说明](docs/performance.md)。[初始化脚本](deploy/setup-redis.sh)仅适用于新安装、由本站独占的空 Redis 实例。

推送到 `mty-dev` 不等于上线。已安装发布脚本的服务器可按[发布与日常运维](docs/operations.md)执行以下操作。[发布脚本](deploy/deploy-whut-acm)按上次成功版本增量部署，可先执行 `sudo deploy-whut-acm --plan`。

```bash
sudo /usr/local/sbin/deploy-whut-acm
curl -fsS http://127.0.0.1:8080/api/health
```

发布失败时脚本可回退应用产物，**不会自动还原数据库**。确认响应中的 `data.status` 和 `data.database` 均为 `UP`。Redis 不参与此健康检查，启用后需在系统监控中单独确认其连接状态。

## 文档导航

| 文档 | 内容 |
| --- | --- |
| [文档索引](docs/README.md) | 按用途选择阅读顺序 |
| [功能与权限](docs/features.md) | 功能模块、积分、ABC、周训练和角色权限 |
| [接口参考](docs/api-design.md) | 当前路由、鉴权、参数、响应与兼容入口 |
| [数据库结构](docs/db-design.md) | 当前表、关键字段、约束与数据流 |
| [架构与重构记录](docs/architecture.md) | 模块边界、后台任务和维护约定 |
| [监控与历史趋势](docs/monitoring.md) | 实时指标、宿主机快照、Prometheus 与 Grafana |
| [周报消息](docs/messaging.md) | RabbitMQ 配置、预览与投递边界 |
| [本地开发](docs/development.md) | 环境准备、本地启动、账号绑定、测试与构建 |
| [生产部署](docs/deployment.md) | 新服务器安装、环境变量、HTTP/IP 与 HTTPS 配置 |
| [服务器与数据库迁移](docs/migration.md) | 电脑中转、备份校验、数据库恢复、切换与回退 |
| [发布与日常运维](docs/operations.md) | 更新发布、健康检查、备份要求、会话与性能排查 |
| [性能检查记录](docs/performance.md) | 已做优化、验证范围与并发验收注意事项 |
| [维护记录](docs/changelog.md) | 已归档的稳定性加固和依赖审计说明 |

后续发布与运维事项见 [维护检查清单](docs/todolist.md)。仓库模板不等于服务器上的实际配置，部署后仍需验收。
