# 发布与日常运维

[文档索引](README.md) · [项目首页](../README.md) · [生产部署](deployment.md) · [数据迁移](migration.md)

本文面向已经部署好的服务器。首次安装、临时 HTTP/IP 和证书配置见部署指南；更换服务器先按迁移指南处理数据，不要只拉代码。

<a id="release"></a>

## 更新代码与发布

迁移后确认服务器的 `origin` 指向本仓库。可先验证拉取：

```bash
cd /srv/whut-training-team
git remote -v
git fetch origin mty-dev
git log --oneline -1 origin/mty-dev
```

上述命令不会替换正在运行的服务。若要更新源码且本地没有冲突，在 `mty-dev` 分支执行 `git pull --ff-only origin mty-dev`。

### 日常增量发布

```bash
sudo deploy-whut-acm --plan   # fetch 并比较版本，不合并、不构建、不切换
sudo deploy-whut-acm --check  # 检查当前服务和镜像，不拉取代码
sudo deploy-whut-acm          # 正常发布
sudo deploy-whut-acm --full   # 可选：强制重新构建前后端
```

脚本只接受干净的 mty-dev 分支，禁止分叉覆盖，与容器迁移共用发布锁。比较上一次成功版本与远端提交中 backend、frontend 两棵目录树，而不是比较当前 HEAD。没有基准时默认全量。只改文档或部署配置时只快进代码、记录版本，不自动应用环境变更。外部构建参数、根目录依赖或服务器产物被手动更改时使用 --full。

- 前端：npm ci、测试、构建、备份静态文件、校验同步。不重启后端、不重载 Nginx、不触发数据库备份。
- 后端：检查 Nginx、已安装的运行环境、应用和数据库；容器模式额外离线验证镜像和现有 JAR。Maven clean verify 通过后备份数据库与旧 JAR。安装并重启后复查应用、数据库、Docker 健康状态和容器内外 JAR 校验和。混合发布会先完成双方构建，等后端健康后再更新前端。
- 失败：构建失败不重启服务；安装阶段只恢复已动过的部分，回退后再次验证。数据库不会自动还原，Flyway 迁移需向后兼容。新发布的产物备份存于 /var/backups/whut-acm/releases/deploy-*，保留 30 天。

```bash
sudo tail -20 /var/lib/whut-acm-deploy/history.log
sudo cat /var/lib/whut-acm-deploy/current
```

记录包含 UTC 时间、结果、发布范围、原/目标提交、耗时和备份目录。若存在 pending，表示切换中断或回退未能确认，脚本将阻止继续发布。先用 history.log 和备份核对前端、JAR 和数据库状态，恢复到 current 对应的版本并通过 --check 后，再将 pending 移至备份目录留存。不要用仓库 HEAD 直接覆盖 current。

### 安装或升级脚本

适用于已有单机站点，要求先完成初始部署、安装数据库备份命令 /usr/local/sbin/backup-whut-acm-db，核对目录及服务名。原生 Java 回退模式也可用。脚本在宿主机执行构建，只部署可信且已审核的提交。先备份旧脚本，再安装经审核的副本，不从 Git 工作树自动覆盖 root 命令。

```bash
cd /srv/whut-training-team
bash -n deploy/deploy-whut-acm
bash deploy/test-deploy.sh  # 在非 root Linux 开发环境运行，需要 git、rsync、flock
sudo install -o root -g root -m 0700 deploy/deploy-whut-acm /usr/local/sbin/deploy-whut-acm
sudo deploy-whut-acm --check
sudo deploy-whut-acm --plan
```

## 运行状态检查

### 第八阶段：仅将现有 Spring Boot 服务切换到 Docker

适用于已有 `whut-acm.service` 的 Ubuntu 单机，业务 JAR 和前端产物仍由原发布脚本安装。**不启动第二个后端，不重建 MySQL，不更改前端、Redis、Prometheus 或 Nginx 地址。** 需要 Docker Engine、systemd、curl、flock、可用的原生 Java 21 回退环境和现有备份脚本。首次切换前确认 `/opt/whut-acm/training-backend.jar` 是已验证的发布版本，核对 `/etc/whut-acm/` 下的生产配置和 Redis 配置。

从已核验的仓库版本操作；先检查脚本和镜像摘要再执行：

```bash
cd /srv/whut-training-team
sudo docker pull "$(sed -n 's/^image=//p' deploy/backend/run-container.sh)"
sudo bash deploy/backend/migrate.sh preflight
# 维护窗口执行，会短暂停机
sudo bash deploy/backend/migrate.sh switch
sudo bash deploy/backend/migrate.sh check
```

- `preflight` 在无网络、无生产凭据的临时容器中检查 JAR 分层，不启动 Spring。切换时与日常发布共用锁，备份数据库、JAR、原服务和发布脚本。旧服务停止后才启用 systemd 覆盖配置；启动、健康检查或 Nginx 配置验证失败时尝试自动恢复原生 Java。
- `whut-acm.service` 负责启动、优雅停止和异常退出重启；Docker 使用前台运行、退出自动删除的容器，不另设重启策略。Docker 健康标记本身不触发重启。使用主机网络复用回环服务，HTTP 固定监听 127.0.0.1:8080。容器使用宿主机 whut-acm 的非 root UID/GID，只读挂载 JAR，仅日志目录和临时空间可写，内存上限 1792 MiB，JVM 堆上限 1 GiB。资源面板的 JVM 口径可能变成容器限额，主机指标见 Prometheus。
- 只向 Docker 客户端授予启动权限，不将业务用户加入 docker 组，不给容器挂载 Docker socket。systemd 继续解析原环境文件，按变量名传入；Docker 管理员能够读取容器环境，勿分享完整 inspect 输出。新增变量时同步维护启动脚本白名单。
- **日常发布仍用 deploy-whut-acm**，应用更新和回退均通过替换 JAR 并重启同一服务生效，不依赖镜像仓库在线。运行脚本安装在 `/usr/local/lib/whut-acm/`，覆盖配置为 `/etc/systemd/system/whut-acm.service.d/50-container.conf`。普通拉代码不会自动更换这些文件。不要清理固定摘要镜像。更新运行时前先用已安装版本对应的脚本回退，再用新版本预检和切换。

仅回退运行环境（保留当前 JAR 和数据）：

```bash
sudo bash deploy/backend/migrate.sh rollback
systemctl is-active whut-acm
curl -fsS http://127.0.0.1:8080/api/health
```

若 Docker 不可用且无法确认容器已停止，脚本会拒绝并行启动原服务。先恢复 Docker 并核实原容器已退出，切勿重复启动调度任务。

### 单独容器化 Redis

此方案仅迁移排行榜缓存。MySQL 和 Nginx 继续由宿主机管理，后端可采用上面的主机网络容器。后端仍连接 `127.0.0.1:6379`，无需迁移业务数据或修改后端连接参数。缓存切换后会重新填充。

首次迁移的前提：已通过 `deploy/setup-redis.sh` 初始化本站独占的原生 Redis；服务器已安装 Docker、Compose v2 和 redis-cli。请先确认本机 16379 端口空闲，并从仓库根目录执行：

```bash
sudo bash deploy/migrate-cache.sh prepare
sudo bash /opt/whut-cache/migrate-cache.sh switch
```

`prepare` 只运行一次，在 `/opt/whut-cache` 保存模板、脚本和包含密码摘要的 ACL 文件。不要将该目录提交到仓库。后续更新仓库不会自动替换运行配置。容器用固定镜像摘要、只读根文件系统和非 root 用户，内存上限 128 MiB，Redis 淘汰阈值 64 MiB，不持久化。

`switch` 先在本机 16379 测试认证、权限和读写，成功后才停止原生服务。正式端口和后端健康检查通过后关闭原生 Redis 自启动，保留原软件与配置。切换阶段失败时脚本尝试恢复原生服务。切换后**不要同时启动两个 Redis**；轮换凭据时也要同步更新容器 ACL 和原生回退配置。

```bash
# 查看容器及验证实际读写
sudo docker compose -f /opt/whut-cache/compose.cache.yaml ps
sudo bash /opt/whut-cache/migrate-cache.sh check

# 仅需退回原生 Redis 时执行
sudo bash /opt/whut-cache/migrate-cache.sh rollback
```

### 网站服务

```bash
systemctl is-active nginx mysql whut-acm
curl -i http://127.0.0.1:8080/api/health
journalctl -u whut-acm -n 100 --no-pager
systemctl list-timers whut-acm-backup.timer --all
```

健康接口应返回 HTTP 200，且 `status`、`database` 为 `UP`。继续保留每日数据库备份并定期验证恢复；源码迁移不会搬迁或删除服务器数据库。

健康检查只探测本应用及一次数据库查询，不验证 CF、ABC、邮件、备份或所有业务流程。systemd 刚显示 active 也不等于 Spring 已监听端口；结合启动日志与健康响应判断。

日志通过 journalctl 与 LOGGING_FILE_PATH 指定目录查看。prod 默认关闭服务方法级日志，但保留请求级 INFO；连续 request 日志不等于报错，需看 HTTP 状态和异常。前端生产是静态文件，没有 Vite 后台进程：页面问题看浏览器 Network/Console 与 Nginx access/error 日志，确认扩展脚本报错与本站请求分开排查。

## 限流与安全配置核对

下表是仓库两份 Nginx 模板的值，**不是读取线上配置得到的结论**。均按来源 IP 使用漏桶限流，burst 为突发额度，不是固定时间窗内绝对请求数；登录/注册共用 whut_auth 区，同一校园出口可能互相影响。

| 请求 | 速率 | burst（nodelay） |
| --- | --- | --- |
| 一般 /api/ | 5 次/秒 | 30 |
| 登录 | 10 次/分钟 | 5 |
| 注册 | 与登录共用 10 次/分钟 | 3 |
| 刷新令牌 | 60 次/分钟 | 20 |

HTTP/IP 模板设置 limit_req_status=429；当前 HTTPS 模板未显式设置，Nginx 默认拒绝状态为 503。因此不能仅凭 503 判定 Java 挂了，需查看 Nginx error.log 是否出现 limiting requests。旧服务器有自定义规则时以 nginx -T 的实际展开配置为准，输出可能包含敏感配置，不要直接公开。

两份模板都会拦截敏感点文件路径；并不等于具备 WAF 或能阻止所有扫描。HTTPS 模板还依赖系统 proxy_params，启用前核实实际传递的 Host 和转发头；代理信任应限制在本机 Nginx，不能为解决访问问题把 8080 暴露公网。修改规则、限流区或代理 include 后只在 nginx -t 通过时 reload。

## 性能与会话

- 首页积分来自当前请求认证读取的数据库用户，而不是登录时的浏览器缓存；个人积分不放入公共首页缓存，也不额外请求个人资料。首页统计、热力图和 CF 概览独立加载，单个接口慢不会阻塞整页。普通页面已取消持续背景粒子和卡片实时模糊，保留原有墨蓝色主题。
- 每日题校验采用异步任务，前端先快速轮询再退避，离开页面停止浏览器轮询但不撤销已受理任务；CF 请求统一限速，默认启动间隔 2.1 秒，校验优先于普通资料刷新和后台同步。外部服务慢或多人同时校验时仍可能排队。
- CF 资料和比赛信息使用缓存，资料刷新、比赛聚合和校验使用有界线程池；赛事会恢复一天内的持久快照并异步预热。有快照时不等待外站，首次安装/快照过旧且抓取尚未结束时仍可能等待。前端按路由拆分加载。
- 排行榜分页/总数默认短时缓存 3 秒，最多 16 页、估算字符串占用上限 4 MiB；资料、身份、积分写入与事务结束会使其失效，事务内读取不共享缓存。需要诊断对比时设置 `app.leaderboard.cache-ms=0` 并重启；不改变每次请求的认证查询。
- 练习标签缓存 60 秒，题库同步后失效；练习抽题取消 RAND 排序并新增复合索引，发布需留意补建索引开销。完整范围与未解决的大数据量问题见 [性能检查记录](performance.md)。
- 默认 Access Token 为 2 小时，Refresh Token 为 6 小时；正常登录会话最长 6 小时，到期需重新登录。生产环境可通过模板中的 TTL 变量调整。
- CF、AtCoder、牛客、洛谷和 AtCoder Problems 是外部数据源，异常时可能暂时无法刷新或校验。

当前默认配置见 [application.yml](../backend/src/main/resources/application.yml) 与 [异步执行器](../backend/src/main/java/com/whut/training/config/AsyncExecutionConfig.java)：Hikari 最大 10 连接；CF 后台 2 线程/队列 40，校验 2 线程/队列 100，比赛聚合 4 线程/队列 16。CF 统一请求协调器另有 200 个排队名额和默认 30 秒等待上限，不与校验任务队列混为同一限制。

每日题默认上海时间 00:05 生成、周一 00:00 同步 CF 题库（以 YAML 覆盖值为准，不用注解中的兜底值推断），旧推题定时发布已移除。ABC 定时任务默认启动后 30 秒、之后每次完成再间隔 30 分钟执行，周名册默认启动后 45 秒、之后每次完成间隔 30 分钟。它们不是独立服务器 cron，也不是每次打开页面都立即重抓全部数据。

当前没有“40 人并发全部业务已压测通过”的结论。普通页面读取与 40 人同时点击 CF 校验不是同一种负载：前者可受缓存帮助，后者受串行外部请求与队列限制。扩容前先测页面响应、校验端到端等待、错误率、数据库连接和资源使用；不要直接开启多个后端实例绕过进程内锁/统一限速。

### 静态资源压缩与访问慢排查

仓库两份模板都在静态资源的 `location` 内启用文本压缩；旧站点若只压缩 HTML，JS/CSS 仍可能原样传输。**现有服务器需备份并核对实际启用的 Nginx 配置，把这几行合并到处理静态 JS/CSS 的 `location` 内**。不要放进 API 代理，也不要覆盖证书、域名和安全规则。已有同名指令则更新，不重复添加。

~~~nginx
gzip on;
gzip_vary on;
gzip_proxied any;
gzip_min_length 1024;
gzip_comp_level 4;
gzip_types text/css text/javascript application/javascript image/svg+xml;
~~~

保存后仅在语法检查成功时重载：

~~~bash
nginx -t && systemctl reload nginx
~~~

在浏览器 Network 中找到当前实际主 JS 路径（文件名每次构建会变化），然后检查：

~~~bash
curl -fsS -D - -o /dev/null -H 'Accept-Encoding: gzip' https://你的域名/assets/实际文件名.js
~~~

用 GET 检查当前 JS 和 CSS，确认有 `Content-Encoding: gzip` 及 `Vary: Accept-Encoding`。不要用旧文件名或仅检查首页 HTML 判断 JS 已压缩；经过代理时还应在公网域名复测。该配置不需要数据库迁移，代码发布脚本也不会自动覆盖现有 Nginx 站点。

区分网络和后端耗时可以运行：

~~~bash
curl -o /dev/null -sS --max-time 20 -w 'dns=%{time_namelookup} connect=%{time_connect} tls=%{time_appconnect} ttfb=%{time_starttransfer} total=%{time_total}\n' https://你的域名/api/health
~~~

这些字段是从请求开始累计的时间；TLS 阶段明显等待不等于 Java 接口慢。服务器上再对 `http://127.0.0.1:8080/api/health` 做本机检测，并结合浏览器 Network 的具体慢请求、`journalctl -u whut-acm` 与 `free -h`、`vmstat 1 5` 判断网络等待、接口排队或内存/CPU 压力。少量健康检查不能代替实际登录接口和并发压测。

## 备份与验收

- 每日数据库备份至少保留 14 天，并留一份异机副本；定期在独立临时库验证恢复。
- 发布和备份脚本、systemd timer 是服务器上的手工安装文件，clone 不会自动带来；搬迁方法见 [数据迁移指南](migration.md)。
- 发布前备份数据库和旧运行产物，发布后验收登录、绑定、每日题、个人/共享题单及协作权限、训练看板、导出与权限。
- 当前配置与程序的历史加固说明见 [维护记录](changelog.md)；历史审计结果不代表实时安全状态。


---

[返回文档索引](README.md) · [返回项目首页](../README.md)
