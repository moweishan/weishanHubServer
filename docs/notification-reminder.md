# 定时确认提醒（含重复计划与法定工作日历）

核对日期：2026-12-23。2026-12-22 的重复计划扩展已上线；12-23 访谈确认的“重复提醒全配置编辑 + 表单草稿真实测试发送”**已于当日10:40上线**，后端提交 `5fd82c8`、新JAR SHA-256 `9fa134c3…`、MainPID 11179，迁移两次成功且幂等。上线证据与未做真实外发的边界见 [编辑与草稿测试上线记录](../../deployments/20261223-edit-draft-test.md)，此前证据见 [重复计划上线记录](../../deployments/20261222-recurrence.md)。主迁移 [20261222_add_notification_reminder.sql](../sql/20261222_add_notification_reminder.sql)，重复计划增量 [20261222_add_reminder_recurrence.sql](../sql/20261222_add_reminder_recurrence.sql)，编辑/测试增量 [20261223_add_reminder_edit_test.sql](../sql/20261223_add_reminder_edit_test.sql)。

## 1. 产品规则

后台“通知中心 → 定时提醒”手工创建，每条选择一个启用渠道，沿用渠道配置的接收人；任一接收人确认当前轮次。**创建者或管理员可修改自己/任意进行中的重复提醒的全部可编辑配置；一次性提醒及 CONFIRMED/CANCELLED/MISSED 终态不可编辑。** ACTIVE 可取消整条提醒，取消后不可恢复。

### 2026-12-23 编辑规则（已上线）

- 仅 `ACTIVE` 且当前类型为 DAILY/WEEKDAYS/WORKDAYS/WEEKLY 可编辑；编辑请求只能选择这四种重复计划，不能把重复提醒改成 ONCE，也不能把 ONCE 改成重复计划。
- 可编辑：通知渠道（必须启用、Secret 可用、provider 支持）、标题（trim 后1–200）、Markdown 正文（非空≤100000）、计划类型、北京时间 HH:mm、WEEKLY 位掩码、催办间隔1–1440分钟。`detailBaseUrl`、owner、创建审计不变。
- 已发出的每条投递保留 `title_snapshot/detail_snapshot`。编辑绝不重写 SUCCESS/FAILED/CANCELLED 历史快照，旧链接仍展示原内容并沿用其确认/替代状态；旧链接确认仍作用于其所属提醒当前有效轮次。
- 编辑在提醒主体行锁内串行：当前 WAITING 未被结束，下一次催办 = min(保存时刻 + 新间隔, 按新计划从保存时刻起的下一次未来日历边界)，round_no/round_scheduled_at 不改；当前轮尚未完成的 PENDING/SENDING 尝试刷新为最新标题/正文快照。发送取得主体锁后以 `SELECT … FOR UPDATE` 当前读重读投递，保证跨整个发送事务读到编辑已刷新的快照；渠道在发送时使用提醒保存后的渠道。
- 当前轮 CONFIRMED（等待下一计划）或 NONE（尚未触发）：直接从保存时刻按新配置计算下一未来触发；NONE 同更新 first_send_at 为新的首次未来触发，已有历史的 first_send_at 保留。

### 草稿测试发送规则（已上线）

- 仅创建/编辑弹窗内“测试发送”：取当前**未保存**的渠道、标题、正文草稿（不要求保存成功，不提交计划字段）；每次点击真实调用所选启用渠道的企业微信发送能力，可能实际触达配置的接收人。
- 测试消息为独立 `CARD`，卡片标题加 `【测试】`，正文前带测试说明；使用独立票据和 `notification_reminder_test_message` 记录，不写入 `notification_reminder` 或 `notification_reminder_delivery`、普通通知记录、不创建轮次、不改变催办/下一计划/最近送达/历史。
- 平台接受后记录 `SUCCESS`、消息 ID、sent_at、expires_at=成功时间+1小时；失败记录 `FAILED` 与脱敏错误，返回表单提示。平台已接受但本地标记失败时不会给出有效预览。无自动重试。前端按钮发送中禁用，防止同页面重复点击。
- 打开测试卡片走既有 `/notification/detail/{token}`：成功后1小时内微信/企业微信 UA 免登录，或已登录且具 `notification:record:query`；返回 `preview=true`、无 `reminder`。前端只读展示草稿标题与全文，无确认按钮、不请求问题/确认接口。预览过期后微信 UA 不可见；登录有权限可查看过期提示；失败/不存在票据404。测试票据不能调用 confirm。

每条提醒设置一个本地时刻（北京时间 Asia/Shanghai），计划类型：

| 类型 | 含义 | 首次与后续 |
| --- | --- | --- |
| `ONCE` 仅一次 | 指定完整首次日期时间，只触发一轮 | 确认或取消后终态；首次计划错过即 `MISSED`，不补发 |
| `DAILY` 每天 | 每天同一时刻触发新一轮 | 确认只结束本轮，下一自然日同时间继续 |
| `WEEKDAYS` 固定工作日 | 固定周一至周五，不识别节假日与调休 | 同上，周末跳过 |
| `WORKDAYS` 法定工作日 | 默认周一至周五，叠加后台可维护的节假日/调休上班日 | 节假日跳过，调休周末照常；首轮和后续由系统时钟严格取下一次未来计划 |
| `WEEKLY` 自定义每周几 | 位掩码选择周一至周日的一个或多个星期 | 只在勾选星期触发；周一=1、周二=2、周三=4、周四=8、周五=16、周六=32、周日=64 |

每条提醒另设催办间隔 1–1440 分钟，默认 5。每轮首次触发后，未确认按间隔继续发送；发送失败如实落库，下一轮内节拍继续，不额外即时重试。

### 轮次、确认、替代和错过的语义

- 一次性：确认记录本轮知悉后终态 `CONFIRMED`，取消进入 `CANCELLED`。
- 重复计划：确认只结束当前轮的催办，整条系列仍 `ACTIVE`，下一次日历计划仍会再次提醒。
- 到下一次日历计划仍未确认：新一轮自动开始并替代旧轮，旧轮未确认送达标为 `SUPERSEDED`，旧链接只读显示“已被新一轮替代”，不能确认/停止新轮；新轮独立通知、独立链接。每条提醒任一时刻最多一个有效轮次。
- 确认/取消仍与在途发送按提醒主体行锁串行；确认/取消返回后不会再有该提醒的已领取投递继续发送。日历修改不撤销历史或当前 WAITING 轮次。
- **错过不补发**：调度宽限 `notification.dispatch.reminder-grace-ms` 默认 30000 毫秒。`next_send_at + grace < now` 视为错过；重复计划跳到未来日历/轮内节拍，一次性首次计划改 `MISSED`，已开始的一次性轮内错过催办节拍则跳到下一未来节拍，不生成过期投递。恢复延迟在宽限内仍属正常调度。
- 确认/取消：创建者或管理员可取消 ACTIVE 整条系列；一次性已确认/已错过或已取消终态不可取消/恢复。
- 每次 `SUCCESS` 送达独立票据；自该次平台接受起一小时，微信/企业微信 UA 可免登录读取和提交确认，过期需登录且具 `notification:record:query`。每次 GET/POST 都重新鉴权。确认后的送达保持只读已确认，即使系列后续继续或被取消；取消系列只影响未确认送达；被替代只影响旧轮 OPEN 送达。

## 2. 数据模型

主表 `notification_reminder` 新增：`schedule_type`（默认 ONCE 兼容旧数据）、`schedule_time`（HH:mm）、`schedule_days`（tinyint unsigned 位掩码）、`round_no`、`round_state`（NONE/WAITING/CONFIRMED）、`round_scheduled_at`。原有 `first_send_at` 保存首次绝对触发，`next_send_at` 保存下一次到期（轮内节拍、日历边界或下一次计划），`status` 增加 `MISSED`。

`notification_reminder_delivery` 新增：`round_no`、`ack_state`（OPEN/CONFIRMED/SUPERSEDED）、`ack_at`、`ack_via`、`ack_by`、`superseded_at`。传输 `status`（PENDING/SENDING/SUCCESS/FAILED/CANCELLED）与确认 `ack_state` 独立；确认/替代只更新实际 `SUCCESS` 的确认状态。2026-12-23 增量另加 `title_snapshot varchar(255)`、`detail_snapshot mediumtext`，首次升级从提醒主体回填已有送达；`delivery_kind` 默认 REMINDER 为迁移预留字段，新草稿测试不使用此表。

新 `notification_reminder_test_message` 独立保存 owner、channel_id、草稿标题/正文、token_hash/token_cipher、detail_base_url、status(PENDING/SUCCESS/FAILED)、wecom_msg_id、error_message、sent_at/expires_at、create_by/create_time/update_time；token_hash 唯一，带 owner/create_time 索引。一个测试记录无任何确认或计划语义。

新增 `notification_workday_exception(work_date PK, day_type HOLIDAY|WORKDAY, label, source BUILTIN|ADMIN, …)`。默认周一至周五上班；`HOLIDAY` 覆盖为不上班，`WORKDAY` 覆盖为上班。日历计算明确使用 `Asia/Shanghai`，纯算法 `NotificationScheduleService` 对首次/后续一律严格晚于给定时点。

增量 SQL：

- 只新增列/索引/表/菜单权限，并以 `information_schema` + `PREPARE` 保证 MySQL 5.7 可重复执行。
- 旧提醒只有一次性整体确认：仅当 `round_no=0 AND round_state='NONE'` 时映射旧 ACTIVE/有投递为 WAITING、旧 CONFIRMED 为 CONFIRMED，并回填旧 SUCCESS 送达的确认状态；不会回写新轮次。
- 日历表仅首次为空时写入内置安排，之后重跑不会恢复管理员已删除/修改的条目。
- 新增“通知中心 → 工作日历”菜单及 `notification:workday:list`、`notification:workday:edit`，只给启用管理员角色补授。

## 3. 内置日历与维护

内置只记录影响工作日判定的例外：落在周一至周五的法定放假日 `HOLIDAY`，以及周末调休上班日 `WORKDAY`；其余周末默认休息。数据源：

- [国务院办公厅关于 2026 年部分节假日安排的通知（国办发明电〔2025〕7号）](https://www.gov.cn/zhengce/content/202511/content_7047090.htm)：内置 19 个节假日例外、6 个调休上班日。
- [国务院办公厅关于 2027 年部分节假日安排的通知（国办发明电〔2026〕10号）](https://www.gov.cn/gongbao/2026/issue_13106/202611/content_7086651.html)：内置 18 个节假日例外、5 个调休上班日。

2026 调休上班：1/4、2/14、2/28、5/9、9/20、10/10。2027 调休上班：1/31、2/14、5/8、9/26、10/9。2027 通知中春节“周日”脚注已按官方更正为周五。节假日范围中的工作日日期均已逐条列出。2028 起未录入前按默认周一至周五计算，管理员可提前维护。

后台维护接口均走 JWT 与方法权限：

| 方法 | 路径 | 权限 | 说明 |
| --- | --- | --- | --- |
| GET | `/notification/workday/list?year=2026` | `notification:workday:list` | 按年读取例外，可省略 year；返回按日期排序 |
| POST | `/notification/workday` | `notification:workday:edit` | 新增 `workDate`、`dayType`（HOLIDAY 或 WORKDAY）、`label`；日期已存在返回 409 |
| PUT | `/notification/workday` | `notification:workday:edit` | 按日期修改类型与名称；不存在 404 |
| DELETE | `/notification/workday/{workDate}` | `notification:workday:edit` | 删除例外，该日恢复默认星期规则 |

保存/删除在同一事务内立即重算所有 ACTIVE 的 WORKDAYS 提醒下一次未来触发：

- 当前 WAITING 已开始轮次不被撤回。轮内下一次未来节拍按 `round_scheduled_at + k × interval` 计算，并与新日历的下一次未来触发取较早者；若当前轮次继续，只是把未来边界钳制到新计划。
- 已完成上一轮或尚未开始的，直接计算新日历下一个未来工作日。
- 不生成投递、不删除历史、不修改已发送文案；并行调度仍由提醒主体行锁串行。

## 4. 后台提醒接口

权限 `notification:reminder:list/query/add/cancel/edit`；普通用户只读/编辑/取消自己创建的提醒，管理员可管理全部。`test-send` 不另设权限，拥有 `add` 或 `edit` 的账号可真实发送当前草稿；编辑和测试日志均排除正文。普通角色需按业务需要授予新增的 `notification:reminder:edit`，迁移只自动授予启用中的管理员角色。

| 方法 | 路径 | 权限 | 说明 |
| --- | --- | --- | --- |
| GET | `/notification/reminder/list?title=&status=&channelId=&scheduleType=&pageNum=&pageSize=` | `notification:reminder:list` | 调度摘要，不含正文、确认人/取消人审计字段 |
| GET | `/notification/reminder/channel-options` | `list`/`add`/`edit` 任一 | 启用渠道安全选项 |
| GET | `/notification/reminder/{id}` | `query`/`edit` 任一 | 主体与最近 100 次投递（含轮次、确认/替代状态），不含票据密文；编辑回填正文 |
| POST | `/notification/reminder` | `notification:reminder:add` | 创建；审计日志排除正文 |
| PUT | `/notification/reminder/{id}` | `notification:reminder:edit` | 编辑进行中重复提醒全配置，请求字段同创建但无 firstSendAt且不允许 ONCE；已发快照不变，当前轮后续催办与未来计划即时生效 |
| POST | `/notification/reminder/test-send` | `add`/`edit` 任一 | 请求 `{channelId,title,detail}`，真实发送表单未保存草稿，返回 `{success,status,message,testId}`；不返回票据/接收人/Secret |
| PUT | `/notification/reminder/{id}/cancel` | `notification:reminder:cancel` | 取消整条系列 |

创建请求示例（重复计划传 `scheduleTime`，不要求 `firstSendAt`；旧客户端省略 `scheduleType` 仍按 ONCE）：

```json
{
  "channelId": 7,
  "title": "每个工作日服药提醒",
  "detail": "## 请在上午服用",
  "scheduleType": "WORKDAYS",
  "scheduleTime": "09:00",
  "intervalMinutes": 5
}
```

`WEEKLY` 需同时传 `scheduleDays:9`（周一+周四）。非法类型/时间/位掩码、空周选择、已过的一次性时间、渠道停用/缺 Secret/provider 不支持、主密钥不可用、详情地址无效均在创建事务拒绝并回滚。

## 5. 调度、发送与确认

1. `NotificationReminderScheduler` 沿用通知模块单守护线程和 `notification.dispatch.scan-interval-ms/batch-size/enabled`。到期查询仅取 ACTIVE 且 `next_send_at<=now`。单条生成异常不阻断同批其他提醒或 PENDING 派发。
2. `NotificationReminderOccurrenceService.materializeDue` 锁主体后先判断宽限。正常到期：
   - ONCE NONE 或重复 NONE/CONFIRMED：开始新一轮 `round_no+1`，WAITING，记录名义 `round_scheduled_at`。
   - 重复 WAITING 且 `next_send_at` 已到 `nextAfter(round_scheduled_at)` 日历边界：先把旧轮 OPEN 送达标 SUPERSEDED、取消 PENDING，再开始新轮。
   - 否则是同一轮下一次催办节拍，轮次不变。
   每次生成一条独立加密票据投递；下一到期为 `scheduled_at + interval`，重复计划若该值不早于下一日历边界则钳制到边界。
3. `NotificationReminderDispatchService` 先独立提交条件 UPDATE 领取（PENDING→SENDING，要求提醒 ACTIVE、当前轮 WAITING、`round_no` 匹配、ack OPEN）。`NotificationReminderSendService.sendClaimed` 再在单事务锁主体，以锁定读重读投递刷新快照，确认仍 ACTIVE/WAITING/同轮/OPEN 后使用投递 `title_snapshot/detail_snapshot`（旧行空时回退主体）和提醒保存后的渠道调用有界企业微信 SDK，成功/失败与最近送达时间在同一事务落库；异常补偿失败，不把已领取 SENDING 还原 PENDING 重发。因此编辑等主体锁时，在途发送要么用旧快照完成且不被追溯，要么在锁后发送已刷新新快照。
4. 重复计划的下一日历边界在确认时重新按服务端 `now` 严格取未来，确认后状态仍 ACTIVE、round_state=CONFIRMED、next_send_at=下一计划。若确认请求到达时旧轮日历边界已到但调度线程尚未接手，同样视为旧链接被替代，409，不允许跳过新计划。
5. 确认事务锁主体，更新提醒本轮 CONFIRMED 与最新确认审计、把本轮所有 SUCCESS/OPEN 送达标为确认、取消 PENDING。仅首次确认改变；重复提交已确认链接幂等。取消将系列 CANCELLED；OPEN 送达由系列状态只读取消。
6. 启动恢复仍将遗留 SENDING 标 FAILED 结果未知，下一正常排程继续；当前按单实例设计，多实例滚动发布未支持。SDK 默认有界超时，确认可能等待在途结束。

## 6. 公共确认页

- `GET /notification/detail/{token}` 对提醒返回 `reminder.status`：按该次送达计算 `OPEN→系列 ACTIVE/CANCELLED/MISSED`、`CONFIRMED` 或 `SUPERSEDED`；`confirmedAt` 取本次 `ack_at`，取消时间仅有效取消状态返回。不暴露内部编号、接收人、Secret、票据哈希或登录用户名。
- `POST /notification/detail/{token}/confirm` 无请求体。普通浏览器需登录且 `notification:record:query`，微信 UA 仅在该次成功起一小时内；到期、被替代、系列取消均只读且 POST 409。`WECHAT` 不保存用户名，`LOGIN` 保存后台用户名。确认仅代表知悉当前轮次，不代表后续业务完成。
- 响应/页面继续不缓存、不索引、无 Referer 泄漏；Markdown 使用现有安全过滤，不写本地存储。
- 草稿测试预览走同一 GET 路由的第三段回退（普通通知→提醒送达→独立测试记录），返回 `preview:true` 与无 `reminder`；页面显示“测试消息预览”和只读说明，不渲染确认/问题组件。POST 确认只查正式送达表，测试票据404。

## 7. 前端

- 提醒管理：`web/src/views/notification/reminder/index.vue`。创建表单可选五种计划；仅一次显示日期时间，重复显示北京时间选择器，自定义每周显示七天复选；催办间隔/渠道/标题/Markdown 正文保留。ACTIVE 非一次性行在 `notification:reminder:edit` 权限下显示“编辑”，回填后可在四种重复计划间切换并保存全配置；弹窗底部“测试发送”在创建/编辑模式均测试当前未保存内容并展示成功/失败提示。列表显示计划摘要、下次触发、状态（含已错过）；详情显示本轮状态/轮次、投递传输状态与独立确认状态。
- 工作日历：`web/src/views/notification/workday/index.vue`，路径 `/notification/workday`，菜单 component `notification/workday/index`；按年查询、新增/编辑/删除例外，内置/后台维护来源可见，修改日期禁用，保存提示即时重算。
- 公共确认：`NotificationReminderConfirm` 对 ACTIVE 显示“确认已知悉，停止本轮催办”；CONFIRMED/CANCELLED/SUPERSEDED 只读。重复确认文案明确仍会按日历再次提醒；被替代显示只读说明。

## 8. 验证与边界

```powershell
# server（JDK17）
mvn -Dtest='NotificationReminder*Test,NotificationScheduleServiceTest,NotificationWorkdayServiceTest,NotificationMapperXmlTest' test
mvn test

# web
npm run test:notification
node tests/notification/reminder.browser.mjs
node tests/notification/reminder-admin.browser.mjs
node tests/notification/workday-admin.browser.mjs
npm run build:prod
```

2026-12-22 本地第二轮结果：后端全量 **239 项，0 失败/0 错误，1 项既有跳过**；前端通知测试 **19 项通过**；生产构建通过；三个隔离 Chromium 流程通过（手机确认/只读替代、后台创建每天计划与轮次历史、工作日历新增/编辑/删除）。随后生产部署并验证：新迁移 MySQL5.7 连续两次成功且幂等，旧用户1条提醒/7条送达兼容保留，日历48行；新JAR/前端哈希匹配；真实验收1条 DAILY 消息自动跨边界开第2轮，旧轮转 SUPERSEDED、旧链接只读且409，新轮确认后系列仍 ACTIVE、下一触发次日同时间；测试行清理。线上页面合成 API 验证通过，无新资源错误。详见上线记录。

2026-12-23 线上反馈修复：`NotificationReminderCreateRequest.firstSendAt` 仍残留旧 `@NotNull`，导致控制器 `@Validated` 在进入服务层前以“请选择首次发送时间”拒绝所有重复计划；生产日志已确认 `MethodArgumentNotValidException`。移除该注解，ONCE 仍由 `NotificationReminderService.create` 按服务端时钟校验。新增 `NotificationReminderRequestValidationTest` 覆盖 DAILY/WEEKDAYS/WORKDAYS/WEEKLY 不带 firstSendAt 的 Bean Validation 及通用约束；后台浏览器测试新增从默认每天切到法定工作日并创建成功的回归。修复后后端全量 **241 项、0失败/0错误、1项既有跳过**，前端通知19项、后台回归流程通过。修复包 SHA-256 `c7a104e2…` 已部署上线，MainPID/PIDFile=16257，验证码200且无新参数校验/资源错误；未持有真实后台登录态实际提交生产表单。详见 [热修复记录](../../deployments/20261223-reminder-validation-hotfix.md)。

2026-12-23 后续线上反馈：创建落库成功但列表不显示新类型。原因是实体 `scheduleType` 默认 `ONCE` 被 Spring 绑定成列表隐式筛选。已移除字段默认值、空白筛选归一 null；无筛选时展示所有类型，只有明确传 `scheduleType` 才过滤。新增回归后后端全量 **242项、0失败/0错误、1项既有跳过**。修复包 SHA-256 `7815f7b5…` 已上线，MainPID/PIDFile=20548，短时健康正常，用户3条新建WORKDAYS与原ONCE记录均保留。详见 [列表筛选热修复记录](../../deployments/20261223-reminder-list-filter-hotfix.md)。

2026-12-23 线上工作日历数据维护：按用户要求解析国务院2027年官方通知并直接事务更新生产表，删除2026年全部日历例外；线上最终只保留2027年34行（29个完整官方节假日日期+5个调休上班日）。这比初始迁移种子更完整地保留了落在周末的放假日，判定结果等价。操作备份、解析清单与提醒核对见 [2027日历数据维护记录](../../deployments/20261223-workday-calendar-2027.md)。

2026-12-23 编辑与草稿测试结果：后端全量 **250 项、0 失败/0 错误、1 项既有跳过**；前端通知 **20 项通过**、首页4项、生产构建通过；隔离 Chromium 流程覆盖：编辑弹窗测试未保存草稿只调用 `/test-send`、真实请求载荷只有当前渠道/标题/正文且不修改原提醒；随后编辑渠道/计划/间隔/正文，保存载荷/列表即时刷新；手机端测试预览只读无确认且不调用确认/问题接口。生产迁移 MySQL5.7 **两次成功**，17条旧送达快照全回填，测试表建立且无正式提醒/投递参与；新JAR/PID11179健康、新前端哈希实际服务；上线后用一条受控SUCCESS测试表夹具走公网预览：微信UA code200/previewtrue/无reminder，普通浏览器401，confirm404，夹具清理为0。边界见上线记录：未真实调用企业微信外发、未登录后在线编辑或发送；源码提交与文档已推送到 origin/master。

已知边界：单实例部署；确认/取消等待在途 SDK 有界调用；日历初始内置2026/2027（线上目前只保留维护后的2027完整范围），其他年份及之后调整需管理员维护；没有网络校时，依赖主机时钟；不提供暂停、恢复、删除终态或编辑一次性提醒。草稿测试发送是真实外部发送，每点击一次发送一条，可能触达配置的接收人；没有业务级发送配额、定时清理历史测试记录或真实终端排版验收。新功能已上线，但真实外发/真实登录后编辑仍待用户页面验收。
