# 接口参考

[文档索引](README.md) · [功能与权限](features.md) · [数据库](db-design.md)

按 2026-10-28 的当前源码核对。本文是已有接口的对接说明，不是待实现设计；精确字段以 [Controller](../backend/src/main/java/com/whut/training/controller/) 与 [DTO](../backend/src/main/java/com/whut/training/domain/dto/) 为准。生产环境在网站同源下请求 `/api`，本地开发由 Vite 代理到 8080。

## 1. 响应、认证与错误

除下面注明的例外，成功响应为：

```json
{"code":200,"message":"success","data":{}}
```

- 普通业务接口由全局异常处理返回对应 HTTP 状态及 `{code,message,data}`：400 参数/业务条件不符，401 登录失效，403 权限不足，404 不存在，409 冲突，500 内部错误，503 外部服务/队列暂不可用。不能只检查 HTTP 200，也不能假设所有错误都包在 HTTP 200 中。
- **首页成功响应直接返回对象，没有外层 code/data；Excel 成功响应为二进制文件。** Nginx 拦截或限流响应也不保证是 JSON。
- `/api/**` 由 Spring Security 默认要求 `Authorization: Bearer <accessToken>`。例外仅为 GET/HEAD 健康检查和 POST 注册、登录、刷新、注销。刷新、注销必须提供有效的 `X-Refresh-Token`，过期的访问令牌不妨碍刷新。
- 管理员指 `ADMIN` 或 `SUPER_ADMIN`；超管指 `SUPER_ADMIN`。角色与 `REGULAR / ACTIVE_TEAM` 成员身份独立。
- 默认访问令牌 2 小时、整个登录会话最长 6 小时；刷新返回新双令牌并消费旧刷新令牌，不延长首次登录的绝对期限。生产可配置 TTL。
- `/api/dev` 调试控制器是例外：部分失败直接返回业务失败对象，HTTP 状态不一定同步。仅用于隔离开发环境，不用它模拟生产错误协议。

### 无需 Access Token 的接口

| 方法与路径 | 请求 / 返回 |
| --- | --- |
| GET /api/health | 数据库探测；成功 data 包含 time、status、database |
| POST /api/users/register | 见下方注册字段；返回 User，不自动签发令牌 |
| POST /api/auth/login | JSON：username、password；返回 LoginResponse |
| POST /api/auth/refresh | 必填 X-Refresh-Token；返回 accessToken、refreshToken |
| POST /api/auth/logout | 必填 X-Refresh-Token，可带 Authorization；注销会话，返回空 data |

注册必填 `username`（最多 50 字符）、`displayName`（最多 50）、`password`（8～64）。选填 `email`（有效邮箱、最多 255）、`realName`（最多 100）、`college`、`className`（各最多 150）。登录名不是 CF Handle，注册不访问 CF。

LoginResponse 包含 `id, username, email, role, uid, codeforcesRating, maxRating, online, lastOnlineTimeSeconds, avatarUrl, codeforcesHandle, pendingCodeforcesHandle, codeforcesBindingStartedAtSeconds, displayName, accessToken, refreshToken`。不要假定登录响应还包含全部个人资料；完整资料另取用户接口。

## 2. 用户、头像与绑定

| 方法与路径 | 权限 | 参数 / 说明 |
| --- | --- | --- |
| GET /api/users | 管理员 | 按 ID 排序的用户列表；没有后端关键词分页搜索参数，管理页在前端筛选 |
| GET /api/users/{id} | 本人或管理员 | 完整 User 资料，不输出密码或 AtCoder 验证码 |
| PATCH /api/users/{id} | 本人或超管 | UserUpdateRequest；普通管理员不能修改他人账号资料 |
| GET /api/users/{id}/public-profile | 已登录 | PublicUserProfile，给其他成员查看的安全资料 |
| GET /api/users/{id}/codeforces-overview | 已登录 | CF 统计快照；缓存/异步刷新，不保证请求时即时抓取完毕 |
| POST /api/users/{id}/codeforces-overview/refresh | 本人或管理员 | 请求刷新 CF 快照 |
| GET /api/users/{id}/daily-heatmap | 本人或管理员 | days 默认 180，最大 365；返回 date、score、colorLevel 列表，不是 CF 全量做题数据 |
| POST /api/users/{id}/codeforces-binding/start | 仅本人 | JSON：handle；返回验证题目、开始和截止时间等信息 |
| POST /api/users/{id}/codeforces-binding/finish | 仅本人 | 无请求体，验证后返回 User |
| POST /api/users/{id}/atcoder-binding/start | 仅本人 | JSON：handle；返回临时 Affiliation 验证码等信息 |
| POST /api/users/{id}/atcoder-binding/finish | 仅本人 | 无请求体，验证后返回 User |

CF 统计快照增加 `ratingStats: [{rating, count}]`，统计去重后的 AC 题目，按难度升序排列；`rating: null` 表示无公开难度的题目，放在末尾。旧快照的 `ratingStats` 为 `null`，读取时仍立即返回旧统计并后台补齐；新快照的空数组表示已同步但暂无 AC 题目。该字段复用现有提交同步和 JSON 快照，无额外外部请求或数据库表结构变更。

### 多平台详情与活动（仅本人）

| 方法与路径 | 返回 / 行为 |
| --- | --- |
| GET /api/users/{id}/platform-details | 四个平台的 PlatformDetails 列表，读取本地并按需调度后台同步 |
| GET /api/users/{id}/platform-details/{platform} | 单平台详情，platform 为 codeforces / atcoder / luogu / nowcoder |
| POST /api/users/{id}/platform-details/refresh | 请求四平台后台更新，立即返回已有快照，不等待外站 |
| POST /api/users/{id}/platform-details/{platform}/refresh | 仅请求当前平台后台更新 |

本人校验同时适用于 GET / POST，管理员也不能用此接口读取其他人的合并活动。PlatformDetails 包含 `platform, accountId, syncedAt, status, partial, note, tagStats, difficultyStats, recentContests, activity, activityMetric, ratingHistory`。`status` 可为 UNBOUND / PENDING / SYNCING / READY / STALE / UNAVAILABLE / DISABLED；STALE 表示保留上次快照但更新暂不可用。未提供的分区为 null，真实空列表为 []，不互相替代。

`activity` 为 `[{date:"YYYY-MM-DD",count:整数}]`，统一北京时间、最近 365 天。`activityMetric=AC_SUBMISSIONS` 的 CF / AtCoder / Nowcoder 可汇总 AC 提交次数（含重复 AC，非首次解题数）；洛谷的 PUBLIC_ACTIVITY 仅作公开活动，不能混入 AC 合计。训练热力图自动汇总四平台，训练记录数为 AC 提交次数与洛谷公开活动的数量之和，以此呈现热度，明确不称作 AC/解题数/积分；另列纯 AC 合计，并保留每日来源拆分。CF 同步将 activity 一并写入原 cf_profile_snapshot，旧快照缺少该字段时后台补齐。

CF 概览与单平台 PlatformDetails 的 `ratingHistory` 独立于 `recentContests`（最近 8 场）：前者最多最近 500 场 Rated 比赛，字段与比赛条目相同。四平台列表及批量刷新响应不携带完整 ratingHistory（投影为 null），避免只看热力图也下载数百场比赛；图表从 CF 概览或单平台详情读取。CF 复用既有 user.rating 同步；AtCoder / Nowcoder 复用既有公开 Rating 历史读取，没有额外逐图外部请求。旧 JSON 快照缺少字段时返回 null 并按需后台补齐，真实无历史为 []，不以最近 8 场冒充完整历史。三平台图表各自使用自身分值，只展示 Rated，不拼接不同平台的 Rating。该升级只新增 JSON 字段，无表结构变更。

非 CF 详情默认缓存 360 分钟（app.platform-details.cache-minutes），手动刷新至少相隔一分钟；失败退避五分钟，队列拒绝退避 30 秒；独立 2 工作者、16 个排队位置、同用户/平台/账号合并任务。外站请求固定 HTTPS 来源、响应有大小/超时限制、无 Cookie、不跟随重定向；分页和访问间隔均有界，不在 HTTP 请求线程等待外站。

AtCoder 使用官方 history/json（仅 IsRated 的 Algorithm 比赛）和 [AtCoder Problems 提交 API](https://github.com/kenkoooo/AtCoderProblems/blob/master/doc/api.md)，每次最多 4 页并共享 >1 秒访问门控；Nowcoder 使用公开 Rating 历史与练习 AC 页，最多 3 页；洛谷使用公开 user/practice 的 passed 难度及 user 的 dailyCounts，不抓提交详情、标签逐题页或需登录数据。各源的条数、公开范围和分页限制在 note / partial 中说明，不承诺全历史覆盖。

资料更新字段：`username, email, password, displayName, realName, college, className, avatar, bio, showProblemTags`。不修改密码时应**省略 password**，不要发送空字符串（DTO 要求非空值长度 8～64）。头像传 `avatar` 而不是 `avatarUrl`，只接受 PNG/JPEG/WebP 的 Base64 data image，字符串最多 700000 字符，不接受外部 URL。前端负责裁剪压缩。

公开资料只包含 `id, displayName, avatarUrl, bio, memberType, codeforcesHandle, atcoderHandle, codeforcesRating, maxRating, totalPoints`，不包含登录账号、邮箱、姓名、学院、班级或审核说明。

CF 绑定窗口为 120 秒，要求验证窗口内向 CF 1A 提交 Compilation Error；AtCoder 窗口为 600 秒，临时修改 Affiliation，成功后可恢复。绑定接口不会代替用户向外部平台提交或修改设置。

### 洛谷与牛客所有权验证

前缀为 `/api/users/{userId}/platform-bindings/{platform}`，platform 仅 luogu / nowcoder。三个接口均仅限本人，管理员也不能查看/代操作他人验证码。

| 方法与路径 | 请求 / 返回 |
| --- | --- |
| GET /api/users/{userId}/platform-bindings/{platform} | 当前已绑定 UID 及本人仍有效的验证挑战 |
| POST /api/users/{userId}/platform-bindings/{platform}/start | JSON：uid，1～18 位正整数文本；生成 10 分钟挑战，不直接绑定 |
| POST /api/users/{userId}/platform-bindings/{platform}/finish | 无业务请求体；读取对应账号简介验证随机码，成功后消费挑战并保存绑定 |

Nowcoder 新挑战使用 24 字符的 `W-` + 无填充 Base64URL 编码，底层仍为 16 个安全随机字节，适配简介 25 字符上限。洛谷继续使用 37 字符的 `WHUT-` + 十六进制格式；不截断旧验证码进行匹配，不改变 UID 绑定、有效期、重试节流和单次消费规则。已有长码可重新开始获取短码，已验证账号不受影响。

返回字段：platform、accountId、verifiedAtSeconds、pendingAccountId、verificationToken、expiresAtSeconds、profileUrl。仅 accountId 非空代表已绑定；待验证不算成功。开始间隔 10 秒、验证间隔 5 秒，过密返回 429；未匹配/过期返回 400，重复账号或挑战已更新返回 409，外部页面无法安全读取返回 503。失败不会覆盖原已验证账号。本轮不增加两平台的训练统计、导出或公开资料字段。

## 3. 每日题与自主练习

以下均要求登录，只操作当前用户记录。

| 方法与路径 | 参数 / 返回 |
| --- | --- |
| GET /api/daily-problem/today | data 为 problems、checkedIn、score、today、makeupEnabled；today 是服务端日期，makeupEnabled 对所有登录用户为 true |
| POST /api/daily-problem/makeup | 所有登录用户，需绑定 CF；JSON：date（YYYY-MM-DD）、problemKey、submissionId；返回异步任务，复用下方轮询接口 |
| POST /api/daily-problem/check-in | JSON：正整数 submissionId；**返回异步任务**而非直接返回最终校验结果 |
| GET /api/daily-problem/check-in/{jobId} | 查询自己的任务；别人任务 403，不存在/已清理任务 404 |
| GET /api/daily-problem/history | days 默认且最多 30，非正数也取 30；包含今天的近 30 天，不展开重抽旧题为额外题位；仅限制查询，不删除旧记录 |
| POST /api/practice/draw | 可选 JSON：minRating、maxRating、tags；返回 drawId、problem |
| GET /api/practice/tags | 可选标签列表 |
| GET /api/practice/history | limit 默认 20；个人抽题记录 |
| DELETE /api/practice/{drawId} | 删除自己的抽题记录 |

任务字段为 `jobId, status, message, ahead, errorCode, result`。状态为 `PENDING / RUNNING / SUCCEEDED / FAILED`；仅 PENDING 返回数值 ahead，表示更早入队且尚未结束的打卡和补交任务数（含执行中），不是全局 CF 请求数或预计秒数。失败任务通常仍由任务查询接口成功返回，必须检查 status/errorCode。成功 result 为 `type, accepted, submissionId, verdict, score`，其中 score 是**当前当天总分**，不是此次新增积分。

正常打卡固定入队日期，校验绑定账号最近 30 条提交中的有效题目与 OK 判定，不额外比较提交创建时间。补交仅限今天前 29 天内尚未完成的有效题目，核对本人的最近 500 条提交、所选题目、OK 判定和北京时间出题当日零点至今的提交时间。补交成功 score 为 0，历史行 makeup 标明补交，checkedIn 表示该题是否完成；dayCompleted 表示当日已有完成记录（含重抽前的题），不限制其他题补交。周记录每天的 makeupCount 为补交题数；只有补交时 status=MAKEUP，有按时完成记录则为 COMPLETED，两者均只计一天。计分和重抽规则见 [功能说明](features.md)。

每日打卡和补交任务保存在 MySQL，重启后可按原任务 ID 查询。相同账号绑定、日期、提交 ID 和补交题目键的进行中请求合并，成功结果自入队起 10 分钟内复用。每人最多 3 个在途任务（含补交），超限 HTTP 429；全局容量不足返回 HTTP 503。已受理任务遇到校验服务 503 时，分别延迟 5、15 秒再试，合计最多执行 3 次；业务校验不通过不自动重试。重启后按原目标日期恢复未完成任务，换绑后旧任务不会给新账号计分。终态结果保留约 1 小时，定时清理。

练习页面提供 800～3500、步长 100 的选项，这是**前端选项范围**，不是后端严格百位枚举校验。省略上下限时后端默认 1200～2000；tags 最多 5 个、同时匹配。练习不校验提交、不计积分，没有 practice check-in 接口。

## 4. 题单

前缀 `/api/problem-lists`，均需登录。可读自己的题单及所有共享题单。仅作者可维护。普通成员保存 shared=true 表示申请公开，管理员可直接发布；响应 shared 表示实际可见性。保存 shared=false 可撤回申请。reviewStatus 为 PENDING / APPROVED / REJECTED 或 null，reviewNote 仅作者可见，reviewVersion 用于防止审核过期内容。摘要含 official（管理员公开）、archived（旧投稿归档）、favorite 和 completedCount（本人收藏与完成数）。

| 方法与路径 | 请求 / 返回 |
| --- | --- |
| GET /api/admin/problem-lists/pending | 管理员：待审且非空的题单摘要 |
| GET /api/admin/problem-lists/{id}/preview | 管理员：预览待审题单、条目和当前版本 |
| POST /api/admin/problem-lists/{id}/review | 管理员：approve（布尔）、version（预览的 reviewVersion）、note（退回必填，最多 500 字符）；不能自审，版本或状态冲突返回 409 |
| GET /api/problem-lists | 可见题单摘要列表 |
| GET /api/problem-lists/{id} | 题单摘要与条目、ownerAvatarUrl、本人 completedItemIds |
| POST /api/problem-lists | name（必填，最多 80）、description（最多 500）、shared |
| PATCH /api/problem-lists/{id} | 同创建字段；仅创建者；历史投稿归档不可修改 |
| PUT /api/problem-lists/{id}/favorite?favorite=true | 收藏公开题单，false 取消 |
| PUT /api/problem-lists/{id}/items/{itemId}/completion?completed=true | 本人手动标记完成，false 撤销 |
| DELETE /api/problem-lists/{id} | 删除题单及条目 |
| POST /api/problem-lists/{id}/items | 添加条目 |
| PATCH /api/problem-lists/{id}/items/{itemId} | 更新条目 |
| DELETE /api/problem-lists/{id}/items/{itemId} | 删除条目 |

条目字段：`title, link, note, problemKey, rating, tags`。link 必填有效 HTTP/HTTPS 地址；本地题库能识别 CF 题目时可补充元数据，否则须提供 title。条目响应新增 addedBy，贡献者 ID 由后端当前身份写入，客户端不能指定。已有他人贡献时共享改私有返回 409。写入锁定题单行；同一题单重复链接返回 409。题单仅一级分类，没有嵌套文件夹。

## 5. 首页、排行榜与比赛

| 方法与路径 | 权限 | 参数 / 返回 |
| --- | --- | --- |
| GET /api/home | 已登录 | top 默认 10，服务限制 1～50；直接返回 HomeOverviewResponse |
| GET /api/leaderboard | 已登录 | page 默认 1、limit 默认 10（最大 100）；data：items、total、page、limit |
| GET /api/contests/upcoming | 已登录 | CF / AtCoder / 牛客 / 洛谷的比赛聚合列表 |
| GET /api/contests/ended | 已登录 | 结束时间在最近 14 天的比赛，按结束时间倒序 |
| POST /api/admin/contests/sync | 管理员 | 后台刷新四站赛程，重拉近 14 天 CF、AtCoder、牛客的赛后数据；与自动任务互斥，重复启动返回 409 |
| GET /api/admin/contests/sync | 管理员 | 自动归档中返回 AUTO，其他时间返回当前实例最近一次手动任务：phase（IDLE/SCHEDULES/DETAILS/DONE/FAILED）、processed、total、incomplete 和 failedPlatforms |
| GET /api/contests/ended/{platform}/{id} | 已登录 | problems 题目与链接；plans 按题号标记当前用户计划（缺失表示未加入，false 待做、true 已完成）；rows 本站成员原榜成绩，standingsReady 区分未同步与无人匹配，myHandle 为本人账号。加入计划复用 POST /api/upsolve-plans |

首页字段：`totalUsers, topUsers, todayProblem, dailySubmissionSummary, problemPoolInitializing, currentUserId, currentUserPoints`。历史命名 totalUsers 表示**过去 7 天有每日题记录的活跃用户数**，不是全部注册数。dailySubmissionSummary 包含 todaySubmissions、todayCheckedInUsers。currentUserPoints 为当前认证用户的数据库积分，不混入共享概览缓存。

排行榜分页/总数默认共享 3 秒的有界缓存，资料、身份、积分写入会失效；完全同分同打卡时间时按 ID 升序稳定分页。比赛接口格式不变，优先返回内存或一天内的持久来源快照并后台刷新；首次没有任何快照时仍需等待抓取，不返回假造的空数据或跳过鉴权。

排行榜只提供总积分排名，排除 SUPER_ADMIN。兼容参数 type 默认 total，当前不切换其他榜单，不能据此推断存在周榜/月榜。

## 6. 旧推题接口下线

原 `/api/push`、`/api/admin/push` 及其子路径不再注册，符合权限的用户访问旧路径返回 404；未登录请求先返回 401，普通成员访问管理路径先返回 403。推荐题目改用上文共享题单接口，仅审核成员题单的公开申请，不恢复原推题流程。

### 校内训练赛

| 方法与路径 | 权限 / 参数 |
| --- | --- |
| GET /api/team-training-contests | 已登录；query：page（默认 1，每页 20 条）；返回 items、page、totalPages |
| POST /api/team-training-contests | 管理员；发布邀请和比赛入口 |
| PUT /api/team-training-contests/{id} | 管理员；编辑发布记录 |
| DELETE /api/team-training-contests/{id} | 管理员；仅移除本站记录 |
| GET /api/team-training-contests/{id}/resources | 已登录；返回本站榜单快照、icpcStatus、practice、CF 账号对应的显示名及文件元信息 |
| GET /api/team-training-contests/{id}/attendance | 管理员；返回现役成员的参赛状态、原 CF 名次，以及可取得的 ICPC 做题数和罚时 |
| POST /api/team-training-contests/{id}/standings/sync | 管理员；赛后使用组织者凭据同步，返回 matchedRows 和 practiceStatus；主榜单失败不替换旧成绩 |
| POST /api/team-training-contests/{id}/editorials | 管理员；multipart 的 file 字段仅支持 PDF 和 UTF-8 Markdown |
| GET /api/team-training-contests/{id}/editorials/{fileId}/download | 已登录；携带访问令牌，返回二进制附件，不缓存 |
| DELETE /api/team-training-contests/{id}/editorials/{fileId} | 管理员 |

发布/编辑 JSON 只需 title、contestUrl、invitationUrl。比赛 ID 从链接提取，不可重复发布；链接只接受 Codeforces HTTPS 的对应路径，不执行服务器端请求。

比赛编号一经发布不可改，可编辑同一场的链接。移除赛事连同本站榜单及题解一起移除。上传上限 900 KiB。新旧比赛均对登录成员开放，现役考勤与管理操作仍限管理员。

ICPC 榜单使用原始 rank、points（通过数）、penalty、problemPoints 和 problemResults（单题错误次数、最佳提交的相对秒数及是否最终判定）。`icpcStatus` 为 AVAILABLE 时才展示本站成绩表。已匹配到正式、虚拟或赛外榜单行的队员统一为 PARTICIPATED；仅练习不计参赛。同一人多条记录使用最靠前的 CF 原名次。

对可展示的 ICPC 榜单，同步时附带扫描 `contest.status`（最多两页，各 500 条）。只记录该场结束后的 PRACTICE / OK，并按已匹配的 CF 账号和题号去重。补题状态为 COMPLETE、PARTIAL、UNAVAILABLE 或 NOT_SYNCED，不替代原始通过数、罚时或排名。

## 7. 管理、训练看板与导出

| 方法与路径 | 权限 / 参数 |
| --- | --- |
| GET /api/admin/system | 仅 SUPER_ADMIN；operations 含最近 24 小时的任务与审计汇总、线程池实时占用和周报发布开关；另含实例资源、连接池、接口汇总、CF 队列、打卡与补交队列（checkIns：pending、running、succeeded、failed、reused、rejected）、本地缓存与赛程熔断状态。redis 含 state（UP、DISABLED、BYPASS）、hits、misses 和 errors。memory 含 used、total、available、cached、processRss 和 swap（used、total），均为字节，不可用的字段为 null；[内存口径](performance.md#内存读数)。未登录 401，越权 403，禁止缓存 |
| GET /api/admin/system/tasks | 仅 SUPER_ADMIN；每项任务的调度配置、启用与运行状态、最近 10 次记录 |
| POST /api/admin/system/tasks/{key}/run | 仅 SUPER_ADMIN；key 为 daily、pool、archive、roster 或 abc；受理不代表完成。任务已运行或 ABC 关闭时返回 409 |
| GET /api/admin/system/audit | 仅 SUPER_ADMIN；可按 category、actor（ID）、day（YYYY-MM-DD）筛选，before 为向前翻页的记录 ID，每页最多 25 条 |
| GET /api/admin/system/history | 仅 SUPER_ADMIN；range 为 1h、24h（接口默认）或 7d。end、step 为 Unix 截止秒、时段秒数；values 含 cpu、memory（百分数）、load、latency（毫秒）、probes 和 passed（探测总数、成功数）等长数组，按时段升序，缺测为 null。400 非法范围，401 未登录，403 越权，503 未启用或暂不可用。不接收自定义查询或上游地址。 |
| GET /api/admin/users | 管理员；返回用户目录、校内资料、站内身份和四平台已绑定账号 bindings；bindingNames.nowcoder 和 bindingNames.luogu 为当前绑定账号已同步的昵称，缺失时显示 UID；不返回密码、验证码或头像原图 |
| GET /api/admin/users/avatars | 管理员；按逗号分隔的 ids 查询当前页头像，每次最多 20 个用户；仅返回存在的头像 |
| POST /api/admin/users | 管理员；username、email、password、role 必填；普通 ADMIN 只能创建 USER，超管可创建高权限账号 |
| PUT /api/admin/users/{id}/role | 超管；JSON：role；写审计，不能降级最后一位超管 |
| PUT /api/admin/users/{id}/member-type | 管理员；JSON：memberType=REGULAR 或 ACTIVE_TEAM |
| PATCH /api/admin/users/{id}/school-profile | 管理员；仅修改 realName（100 字符）、college（150）、className（150），至少提供一项；省略或 null 保留，空字符串清除。返回更新后的三项校内资料。 |
| POST /api/admin/users/{id}/reset-password | 超管；其他非超管账号重置为 123456 并注销其会话 |
| GET /api/roles | 管理员；角色名称/代码/描述列表 |
| POST /api/admin/daily-problem/redraw | 管理员；query：slot=easy/mid/hard，date 可选默认今天，confirm 默认 false |
| POST /api/admin/daily-problem/regenerate | 管理员；兼容旧单题 daily_problem 的重新生成，返回单个 ProblemView，**不改变当前三档题位** |
| GET /api/admin/training-dashboard | 管理员；现役成员每日题等训练统计 |
| POST /api/admin/training-dashboard/export | 管理员；返回 .xlsx 文件，见下方选项 |
| GET /api/admin/training-dashboard/weekly-export?week=YYYY-MM-DD | 管理员；导出汇总、逐日考勤与 ABC 场次，不含私人说明正文。可选 activeOnly=true 仅导出当前现役成员，hideRealNames=true 隐藏校内资料并处理含本人实名或邮箱的账号和昵称，默认均为 false。 |
| GET /api/admin/atcoder-abc | 管理员；可选 contestId |
| POST /api/admin/atcoder-abc/refresh | 管理员；可选 contestId，刷新跟踪数据 |
| GET /api/admin/atcoder-abc/setting | 管理员；仅查询配置，不触发比赛发现。enabled 默认 false，enabledSinceSeconds 为最近开启时间，关闭时为 null |
| PATCH /api/admin/atcoder-abc/setting | 管理员；JSON：minimumAcCount（0～8）、graceHours（1～168）、可选 enabled（省略保留原开关），可选 query contestId |
| PATCH /api/admin/atcoder-abc/{contestId}/members/{userId}/exemption | 管理员；JSON：exempted、reason（最多 500） |

redraw 的 confirm 当前不改变补记行为，不代表确认后重算历史积分。更换任一档位请使用对应 redraw；没有可用候选题时返回 503，保留原题。

导出 JSON 字段为 `range, includeDaily, includeCodeforcesContests, includeAtCoderContests`，至少选择一种。range 为 WEEK / MONTH / ALL，空或未知值按 WEEK；WEEK 指含今天最近 7 天、MONTH 指含今天最近 30 天，**不是自然周/月**。CF Rated 数据来自同步记录，ABC 来自已跟踪场次；导出不包含自主练习、私人情况说明或人工周状态。成功响应 Content-Type 为 XLSX，文件名见 Content-Disposition。

关闭 ABC 统计时，ABC 看板返回设置和空列表，不执行同步；组合导出请求含 ABC 时返回 409。所选周导出保留状态列并标注“统计已关闭”，不生成 ABC 场次表。

## 8. 周训练与情况说明

| 方法与路径 | 权限 / 请求 |
| --- | --- |
| GET /api/weekly-training/me | 已登录；可选 query week=YYYY-MM-DD，仅本人。所有成员均返回七天进度，未纳入该周名册时 canExplain=false、abcEnabled=false，个人查询不创建考核记录 |
| GET /api/weekly-training/me/review | 仅本人；可选 week=YYYY-MM-DD。practice / previous 为 CF 该周及上周同期统计，contests / priorContests 为 CF 和 AtCoder 的公开榜单匹配结果，plans 为补题状态。时间戳单位秒。refreshing 表示后台正在刷新，缺失快照返回 null，不写入考核记录 |
| POST /api/weekly-training/me/explanation | 该周名册成员；必填 query week；JSON：content（1～2000）、version（非负） |
| GET /api/admin/weekly-training/poster | 管理员；必填 query week，可选 activeOnly（默认 false）。按成员 ID 返回周报长图的三项复盘统计及数据完整性标记，不含姓名、平台账号或说明。 |
| GET /api/admin/weekly-training | 管理员；可选 query week |
| POST /api/admin/weekly-training/{userId}/review | 管理员；必填 query week；JSON：action、status、note、version |

week 归一到上海时区该周周一，不能选未来周。返回 WeeklyTrainingReport：weekStart、weekEnd（周日）、today、abcEnabled、members。成员包含每日完成、比赛结果、automaticStatus、manualStatus、effectiveStatus、explanation、version 和最近 20 条 history。关闭时 contestStatus 为 null，contests 为空列表。

- 自动状态仅看每日题完成天数（含补交）：满 7 天 COMPLETED，否则本周 IN_PROGRESS、历史周 INCOMPLETE；manualStatus 为 AUTO / COMPLETED / EXEMPT / INCOMPLETE。
- 说明审核状态：NONE / PENDING / APPROVED / REJECTED。
- action 为 APPROVE / REJECT / ADJUST；note 必填 1～2000 字。APPROVE、ADJUST 需提供有效 status，AUTO 表示恢复自动判定。
- APPROVE / REJECT 只处理待审核说明；有待审核说明时不能直接 ADJUST。过期 version 或重复处理返回 409，先刷新再操作。
- 个人查询的 members 仅含本人，不以当周名册为前提；管理查询和周报仍按考核名册汇总。权限与统计细则见功能文档，不公开他人说明。

## 9. 开发能力探测与已移除接口

`GET /api/dev/status` 仍需登录：dev profile 返回 active=true，其他 profile 返回 active=false，正常返回而非 500。仅 dev 下存在 GET/POST /api/dev/time、POST /api/dev/time/reset、POST /api/dev/check-in；可调时间及跳过 CF 校验，**不具有生产管理接口的权限边界，不能在公网启用 dev**。

独立签到/签文的 fun-check-ins 接口与自主练习提交校验已移除。平台每日题 check-in 是保留的训练校验功能，不应一起删除。

## 10. 补题计划（仅当前登录用户）

所有路径都从会话确定 user_id，不接受指定其他用户；管理员无额外读取权限。

| 方法与路径 | 请求 / 返回 |
| --- | --- |
| GET /api/upsolve-plans | completed 默认 false；page 从 1 开始；size 默认 20、最大 50；返回 items、pendingCount、completedCount、page、pageSize、total（当前状态总数） |
| POST /api/upsolve-plans | link 必填，最多 1000；title 选填，最多 255；note 选填，最多 1000；返回新记录 |
| PATCH /api/upsolve-plans/{id} | 同新增字段；只修改链接/名称/备注，不改完成状态 |
| PATCH /api/upsolve-plans/{id}/completion | completed 布尔必填；返回更新后记录，重复完成保留首次完成时间，撤销清空完成时间 |
| DELETE /api/upsolve-plans/{id} | 删除本人记录，空 data；不删除已收藏题单内容 |

记录字段：id、title、link、note、completed、createdAt、completedAt；时间为 ISO 字符串，未完成 completedAt 为空。重复链接（包括已完成记录）返回 409；非法链接/分页返回 400；记录不存在或非本人记录均为 404；未登录为 401。链接仅保存，不会触发外部站点访问。

## 11. 统一平台统计（账号绑定页 / 首页 / 个人中心）

`GET /api/users/{userId}/platform-overviews`，仅本人可读（包括管理员也不可读取他人的此接口）。返回固定顺序的 codeforces、atcoder、luogu、nowcoder 四项，每项字段为 platform、accountId、profileUrl、connected、rating、maxRating、solvedCount、syncedAt、dataStatus、partial、displayName、profileInfo。

displayName 是洛谷 / Nowcoder 公开主页昵称，可为 null；它只用于展示，不是唯一标识，不参与验证、换绑或主页链接构造。accountId 始终保留原数字 UID，前端优先显示匹配当前已验证 UID 的昵称，缺失时回退 UID。昵称随统计快照后台更新；本次启动前缺少昵称的旧快照会触发补全，同轮请求去重、失败退避；本次启动后已成功抓取但昵称仍未公开的快照不因名字缺失而重复刷新。

`profileInfo` 为可空的 `{ "fields": { "字段名": "字符串值" } }`，缺失字段省略，数字用十进制字符串，时间戳为秒。仅允许已适配的公开字段，真实零值、负贡献值均保留；不返回邮箱、外站头像、验证码或原网页。旧快照为 null 时后台补齐；已成功同步但没有公开资料时返回空 fields，不因字段缺失持续抓取。

| 平台 | 可能提供的 profileInfo.fields |
| --- | --- |
| CF | country、city、organization、realName（CF 自行公开的姓名，非站内实名）、friendOfCount、contribution、registrationTimeSeconds、lastOnlineTimeSeconds；复用既有统计的 ratedContestCount、attemptedCount、acceptedSubmissionCount，后两项仍受最多 10000 条提交采样限制 |
| AtCoder | country、organization、globalRank（Algorithm）、ratedContestCount、lastCompetedDate（YYYY-MM-DD）；不混入 Heuristic 数据 |
| 洛谷 | followingCount、followerCount、attemptedCount（submittedProblemCount）、registrationTimeSeconds；不将用户排名或咕值当作比赛 Rating |
| Nowcoder | globalRank（Rating 排名）、followingCount、followerCount、attemptedCount（题已挑战，兼容旧“题已提交”标签）、submissionCount（次提交）；未知排名省略 |

字段从原有资料请求中解析，不新增逐页抓取。统计快照新增可空 profile_info_json，按用户、平台、已验证账号隔离；公开成员的 CF 详情也只包含 CF 本人公开的资料，不读取站内姓名、学院或班级。

dataStatus 为 UNBOUND（未绑定）、NOT_SUPPORTED（无统计适配器）、PENDING（首次后台同步）、SYNCING（展示旧快照并后台更新）、READY（已有快照）、UNAVAILABLE（读取异常或首次同步失败处于退避期）。未知指标均为 null，不用 0 代替；真实零值仍返回 0。待验证 UID 和验证码不返回，换绑后旧账号快照不会用于新账号。

四个平台均已接入基础统计。请求仅等待本地快照读取；缺失或过期时提交后台同步，不在 HTTP 请求线程抓外部网站。默认缓存 30 分钟；新增三平台用独立 2 工作者 / 40 排队槽，同账号同步去重，失败退避 5 分钟（满队列 30 秒）。`app.platform-statistics.enabled=false` 可停止此概览入口触发同步；`app.platform-statistics.cache-minutes` 控制新增平台快照时效，CF 沿用原有 profile-cache-minutes。

| 平台 | Rating / 最高 | 解题数 | 边界 |
| --- | --- | --- | --- |
| Codeforces | 原有公开统计快照 | 最近最多 10000 条提交去重 AC | 超过采样范围 partial=true；复用原有后台更新 |
| AtCoder | 英文公开主页 Algorithm Rating / Highest Rating | AtCoder Problems 的 user/ac_rank.count | 与每周 ABC 提交请求共享 >1 秒间隔；不是 Heuristic Rating |
| 洛谷 | 公开主页 user.eloValue；最高暂为 null | user.passedProblemCount | 不用 gu.rating（咕值）代替比赛 Rating；隐私字段可为 null |
| Nowcoder | 公开竞赛练习主页 Rating；最高暂为 null | “题已通过” | 不把 Rating 排名或提交次数当作指标 |

缺失字段时 partial=true，前端显示“— / 部分数据”；syncedAt 不是实时保证。上游限流、验证页或页面结构变化时保留上次成功快照，首次失败则显示暂不可用。抓取只访问固定 HTTPS 地址，校验账号标识/页面身份，禁用重定向，不携带用户 Cookie、不执行网页脚本，响应上限 1 MiB、超时有界。不绕过登录/验证码。

首页和个人中心复用 PlatformDataPanel（首页为紧凑模式），与绑定页 PlatformStatistics 均从本接口读取四平台基础数据。切换只改变本地展示，不逐次请求外部平台；缺失指标省略，真实零值仍显示。首页通过 `/profile?platform=平台键` 跳转到相同平台；只有白名单中的四种平台键有效。CF 更多统计展开后才动态加载详情组件、复用既有详情接口，其余平台不伪造逐题图表，公开成员页权限不变。前端仅在 PENDING/SYNCING 时串行重读本地接口，间隔 2.5 秒起逐次延长至最多 10 秒，最多追加 12 次，隐藏页停止续查、离页取消；之后可点击重新加载。ABC 训练验收不变。AtCoder Problems 数据来源及速率规则见[维护者文档](https://github.com/kenkoooo/AtCoderProblems/blob/main/doc/api.md)。
