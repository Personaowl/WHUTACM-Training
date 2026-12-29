# 周报消息（第九阶段）

当前只提供超级管理员 API 和 RabbitMQ 生产端。没有定时投递、群聊凭据、消费者或群发动作。普通开发环境无需 RabbitMQ。未配置时可预览，发布返回 503，网站启动、打卡和训练看板不访问队列。

## 消息接口

两个接口均使用超级管理员 Bearer 会话。不要将管理员令牌交给 Bot。日期格式为 YYYY-MM-DD，周一至周日，使用平台训练日期；只接受已结束周。

- GET /api/admin/system/weekly-briefing：可选 week，默认上一个完整周。data.queueEnabled 仅表示配置已启用，不是探活结果。data.report 为消息正文。
- POST /api/admin/system/weekly-briefing?week=2026-12-21：必须指定周内日期，重新汇总后端数据，不接收外部指定的消息正文。返回 data.messageId、reportKey、status=QUEUED，表示已收到队列确认，**不表示已发到群里**。无现役成员返回 400，并发投递冲突返回 409，关闭或未确认返回 503。超时结果可能不确定，请勿盲目重试。

正文为 UTF-8 JSON，type=weekly-training.v1，reportKey=weekly-training:周一日期，weekStart、weekEnd 为起止日期。members 统计当前现役队员，completed、exempt、incomplete 按训练看板最终状态分类。days 是七项数组：date、completed（当天完成的人数）、viaMakeup（其中仅靠补交完成的人数）。同一天多题只计一人。没有成员标识、姓名、账号、头像或审核文本。

重复手动发布会产生新 messageId，同一周 reportKey 保持不变。后续 Bot 应使用独立的只读消费账号，以 reportKey 控制重复播报，处理成功后才确认；接入前先检查积压，避免补发过时周报。

## 单机部署

1. 使用 deploy/compose.messaging.yaml，安装在 /opt/whut-messaging，项目名 whut-messaging。仅映射 127.0.0.1:5672，命名卷持久化，内存上限 512 MiB，不含管理面板。不要将 AMQP 暴露到公网。
2. 仅首次部署时，在 root 私有环境文件 /etc/whut-acm/rabbit.env（0600）设置 WHUT_RABBIT_ENABLED=true 和独立随机 WHUT_RABBIT_PASSWORD。通过 rabbitmqctl add_user whut_weekly 的标准输入设置同一密码，不在参数中传递密码。专用虚拟主机 whut，只允许配置 whut.weekly.v1、写入默认交换机，不授予消费或管理权限。
3. 使用以下权限配置。新建虚拟主机和用户只做一次，勿覆盖已有凭据。队列可由首次发布声明。

```bash
cd /opt/whut-messaging
docker compose -f compose.messaging.yaml up -d --wait
docker compose -f compose.messaging.yaml exec -T rabbit rabbitmqctl add_vhost whut
docker compose -f compose.messaging.yaml exec -T rabbit rabbitmqctl set_permissions -p whut whut_weekly '^whut\.weekly\.v1$' '^(amq\.default|)$' '^$'
```

4. 备份原启动器，将 deploy/backend/run-container.sh 安装到 /usr/local/lib/whut-acm/，并将 deploy/backend/rabbit.conf 安装到 /etc/systemd/system/whut-acm.service.d/。systemctl daemon-reload 后由 deploy-whut-acm 正常发布后端。停用时将开关改为 false 并重启 whut-acm，无需删除卷。
5. 验证容器健康，并用 rabbitmqctl list_queues -p whut name messages consumers 检查。队列持久、消息持久、最长保留 14 天、上限 64 条，满时拒绝新发布。发布端启用 mandatory、返回检测和 publisher confirms；不会自动重试。单机存储不提供跨节点容灾。

## 验证

正常 Maven 回归不接触 RabbitMQ。可选集成测试 WeeklyBriefingPublisherTest 仅在 WHUT_RABBIT_SMOKE=true 时连接专用虚拟主机 whut-probe，需临时授权该账号在测试区声明、投递与读取同名测试队列。只使用合成数据，完成后撤销测试区权限。不要将测试配置加入生产服务。
