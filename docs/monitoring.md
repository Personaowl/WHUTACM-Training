# WHUT-ACM 历史监控

站内「管理后台 → 系统运维 → 系统监控 → 历史趋势」仅供超级管理员查看，无需登录 Grafana。Grafana 使用独立账号。JVM、连接池、缓存和打卡队列仍只在站内实时查看，没有开放给外部采集器。

历史趋势默认展示最近 1 小时，另可选最近 24 小时和 7 天，分别以 2、5 和 30 分钟为一个时段。曲线表示每个时段的均值，峰值指这些均值的最大值。系统负载取 load1 的时段均值，内存按时段平均可用量计算。探测条表示有记录的检查中是否出现过失败，不把缺测算作成功或失败。数据从安装采集器时开始，空白不是零值。展开明细可逐段查看。

站内实时面板还提供两组独立数据：

- **应用侧**：六个执行线程池的活跃线程与排队量、周报发布开关，以及近 24 小时任务和审计汇总。任务按开始时间统计，中断计入失败，部分完成单列。审计按请求记录时间统计，HTTP 状态码 ≥ 400 计入失败，无结果单列。异步操作受理成功后仍要查看任务最终状态。
- **宿主机侧**：只读快照提供容器、MySQL、RabbitMQ 队列和发布信息。快照超过 150 秒或时间超前超过 30 秒即过期，缺失或过期不能解读成零积压。发布开关不代表消息已送达。

生产配置默认启用历史查询，开发和测试默认关闭。独立部署的后端仅从 127.0.0.1:19090 读取固定聚合；若不部署 Prometheus，可设 WHUT_MONITORING_HISTORY_ENABLED=false 后重启后端。历史数据获取失败不影响实时监控或网站健康。已有监控栈升级：更新 /opt/whut-monitoring/compose.yaml 后，在该目录执行 `docker compose config --quiet` 和 `docker compose up -d --no-deps prometheus`。通过 `curl -fsS http://127.0.0.1:19090/-/ready` 检查就绪状态。

## 查看

本机 PowerShell 打开 SSH 隧道，窗口保持运行（`whut-acm` 为本机 SSH 别名）：

```powershell
ssh -N -o ExitOnForwardFailure=yes -L 127.0.0.1:13000:127.0.0.1:13000 whut-acm
```

打开 [WHUT-ACM 服务概览](http://127.0.0.1:13000/d/whut-training)。用户名为 `admin`，在服务器私有终端以 root 查看 `/etc/whut-acm/monitoring/grafana-password` 获取初始密码。请存入密码管理器，不要写入 Git 或发送到聊天。首次登录后可在 Grafana 内修改密码，初始化文件不会重置已存在的账号。结束 SSH 即可关闭隧道。若本地 13000 被占用，仅修改转发左侧端口与浏览器地址。

## 采集口径

- Prometheus 每 30 秒采集一次。保留时间设为 14 天，数据块尺寸保留阈值 1 GB，先达到的条件生效。WAL 和压缩过程仍可能额外占用空间。Grafana 和 Prometheus 使用独立命名卷；部署前的历史不可回填。
- Node Exporter 仅读取所需的 Linux CPU、内存、负载和系统计数，不挂载主机根目录、Docker 套接字或业务数据。CPU 是近 3 分钟平均非空闲占比；内存按 MemAvailable 计算。
- Blackbox Exporter 从服务器通过 HTTPS 请求本站 /api/health，要求状态码 200、应用和数据库均 UP。耗时包括 DNS、建连和 TLS，不是业务接口平均响应。失败可能是网络、证书、应用或数据库异常，不单指数据库；暂无数据时先检查采集器。整机断网或宕机需要异地监测才能独立确认。
- Grafana 仅发布到 127.0.0.1:13000，Prometheus 仅发布到 127.0.0.1:19090。不要在公网映射监控端口，也不要将查询接口代理到训练平台公开路径。

## 运维

配置源在 [deploy/monitoring](../deploy/monitoring/compose.yaml)，服务器使用独立副本，网站发布脚本不会自动覆盖该目录。镜像固定版本和摘要。Grafana 仅使用 Prometheus 数据源，禁用了不需要的内置数据源插件。日常检查：

```bash
cd /opt/whut-monitoring
docker compose ps
docker compose exec -T prometheus promtool check config /etc/prometheus/prometheus.yml
curl -fsS http://127.0.0.1:13000/api/health
docker compose stats --no-stream
```

需要释放资源时，在该目录执行 `docker compose stop`，恢复用 `docker compose start`。不要删除数据卷。修改单个服务的挂载文件后先校验配置，再使用 `docker compose up -d --force-recreate --no-deps 服务名` 重建对应容器。

## 新服务器首次安装

仅用于全新环境，已有实例不要重新生成密码。先确认 Docker Compose 可用，端口无冲突；换域名需修改 prometheus.yml 中的 target 和 instance。将 deploy/monitoring 下六个文件复制到 root 所有、权限 0700 的 /opt/whut-monitoring 目录。在服务器上以 root 执行：

```bash
set -eu
cd /opt/whut-monitoring
umask 077
mkdir -p /etc/whut-acm
mkdir -m 0700 /etc/whut-acm/monitoring
key=/etc/whut-acm/monitoring/grafana-password
openssl rand -hex -out "$key" 32
chmod 0400 "$key"
chown 472:0 "$key"
chmod 0644 compose.yaml prometheus.yml blackbox.yml datasource.yaml provider.yaml training.json
docker compose config --quiet
docker compose run --rm --no-deps --entrypoint /bin/promtool prometheus check config /etc/prometheus/prometheus.yml
docker compose up -d
```

验收：确认 Grafana 健康、匿名访问仪表盘 API 返回 401；登录后确认主机和站点都有样本、HTTPS 探测为 1，且容器没有反复重启。

## 主机只读摘要

在宿主机安装 deploy/monitoring/collect-status.sh 到 /usr/local/lib/whut-acm（root 0755），将同目录 whut-status.service、whut-status.timer 安装到 /etc/systemd/system。创建 /var/lib/whut-status（root:whut-acm 0750），daemon-reload 后 enable --now whut-status.timer。更新已安装的 run-container.sh 并重启后端以只读挂载摘要目录。禁止挂载 Docker socket。定时器每分钟采集固定服务，150 秒以上标为过期。MySQL 指标来自 performance_schema 的业务库摘要，RabbitMQ 只统计周报，部署记录仅解析固定字段。关闭采集不会阻断业务。
