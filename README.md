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
- 周训练记录：一周内每天至少完成一道每日题即自动达标，支持历史查询和特殊情况说明。AtCoder ABC 统计默认关闭，开启后仅供参考。
- 管理后台：维护成员资料、查看平台绑定状态、审核成员题单与情况说明。训练看板支持导出 Excel 和七天考勤 PNG 长图，长图默认隐藏真实姓名。

具体积分规则、ABC 要求和角色权限见 [功能与权限说明](docs/features.md)。

## 技术栈

| 层次 | 技术 |
| --- | --- |
| 前端 | React 18、Vite 8、React Router 7、Tailwind CSS 4、Radix UI |
| 后端 | Spring Boot 3.3.5、JdbcTemplate、Maven |
| 数据存储 | MySQL 8，保存业务数据和外部平台快照 |
| 缓存与容错 | Caffeine、Redis（可选，Jedis 客户端）、Resilience4j |
| 系统监控 | Spring Boot Actuator、Micrometer，内置超级管理员面板 |
| 周报消息 | [RabbitMQ](docs/messaging.md)（可选），超级管理员预览和手动入队，未启用群发 |
| 生产运行 | Nginx、systemd；支持临时 HTTP/IP 与域名 HTTPS 部署 |

## 缓存、容错与监控

当前采用单后端实例部署。**本地开发无需安装 Redis 或 RabbitMQ**，MySQL 仍是业务数据源。

| 场景 | 处理方式 |
| --- | --- |
| 首页和个人资料 | Caffeine 缓存首页概览与 Codeforces 资料；资料过期时可先返回已有快照，再后台刷新。 |
| 训练排行榜 | 首页前 10 名和完整榜单前 10 页（每页 50 人）先查进程内缓存，再查可选的 Redis，最后查 MySQL。积分或成员资料变更时切换缓存版本；Redis 异常时自动回退。 |
| 赛程同步 | 四个平台独立处理抓取失败。单站连续异常时暂停该站请求，保留已有快照，不影响其他站点或打卡校验。 |

超级管理员可在「管理后台 → 系统监控」查看 CPU、系统内存、JVM、磁盘、数据库连接池、接口耗时、CF 队列、赛程同步和缓存命中率。面板默认每 15 秒刷新一次。详见[缓存配置与监控指标说明](docs/performance.md)。

## 项目结构

```text
backend/                  后端接口、业务服务、数据访问与测试
frontend/                 前端页面、组件与接口请求
deploy/                   环境变量、Nginx 和 systemd 模板、可选 Redis 配置脚本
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

## 发布与验收

首次部署请按[生产部署指南](docs/deployment.md)配置 Nginx、systemd 和 MySQL。如需启用 Redis，请先阅读[配置说明](docs/performance.md)。[初始化脚本](deploy/setup-redis.sh)仅适用于新安装、由本站独占的空 Redis 实例。

推送到 `mty-dev` 不等于上线。已安装发布脚本的服务器可按[发布与日常运维](docs/operations.md)执行以下操作。[发布脚本](deploy/deploy-whut-acm)按上次成功版本增量部署，可先执行 `sudo deploy-whut-acm --plan`。

```bash
sudo /usr/local/sbin/deploy-whut-acm
curl -fsS http://127.0.0.1:8080/api/health
```

确认响应中的 `data.status` 和 `data.database` 均为 `UP`。Redis 不参与此健康检查，启用后需在系统监控中单独确认其连接状态。

## 文档导航

| 文档 | 内容 |
| --- | --- |
| [文档索引](docs/README.md) | 按用途选择阅读顺序 |
| [功能与权限](docs/features.md) | 功能模块、积分、ABC、周训练和角色权限 |
| [接口参考](docs/api-design.md) | 当前路由、鉴权、参数、响应与兼容入口 |
| [数据库结构](docs/db-design.md) | 当前表、关键字段、约束与数据流 |
| [本地开发](docs/development.md) | 环境准备、本地启动、账号绑定、测试与构建 |
| [生产部署](docs/deployment.md) | 新服务器安装、环境变量、HTTP/IP 与 HTTPS 配置 |
| [服务器与数据库迁移](docs/migration.md) | 电脑中转、备份校验、数据库恢复、切换与回退 |
| [发布与日常运维](docs/operations.md) | 更新发布、健康检查、备份要求、会话与性能排查 |
| [性能检查记录](docs/performance.md) | 已做优化、验证范围与并发验收注意事项 |
| [维护记录](docs/changelog.md) | 已归档的稳定性加固和依赖审计说明 |

文档已按当前实现核对；后续发布与运维事项见 [维护检查清单](docs/todolist.md)。仓库模板不等于服务器上的实际配置，部署后仍需验收。
