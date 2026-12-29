# 科协签到系统api文档

这是一个面向桂林电子科技大学三院科协的签到系统（后端部分）

## 管理员账号与换届

### 升级及首次启动

1. 停写并备份数据库，安排后端与管理端同步升级。已由 Flyway 管理的 V1 库启用 `FLYWAY_ENABLED=true` 迁移至 V2。空库同样启用 Flyway。未接入 Flyway 的旧库先按下文检查表结构和唯一索引，保持 Flyway 关闭，由维护者在备份后的库上单独执行一次 [V2 建表脚本](src/main/resources/db/migration/V2__admin_accounts.sql)。不要重跑 V1。
2. 原 `user.role` 只保留历史信息。可用 ``SELECT id, name, dept, role FROM `user` WHERE role > 0`` 核对旧名单。旧值 1 是主席团，2 至 5 分别是软件、多媒体、硬件、安全部。审核后手动授权，不会自动导入密码或提升权限。
3. 删除旧的 `ATTENDANCE_PASSWORD` 配置，设置独立的 `ATTENDANCE_JWT_SECRET`（至少 32 个随机字节）。在一个实例上通过部署密钥配置 `ATTENDANCE_BOOTSTRAP_ID`（10 位真实学号）和 `ATTENDANCE_BOOTSTRAP_PASSWORD`（至少 10 个字符，最多 72 个 UTF-8 字节），仅在账号表为空时初始化。初始超管允许尚无成员记录，待录入同学号成员后会自动显示其姓名。未配置这两项时不生成默认账号。启用 `SPRING_PROFILES_ACTIVE=prod` 时，缺少可用超管或 JWT 密钥不足 32 字节会阻止启动。仅非生产模式允许留空密钥并在重启时生成临时密钥。
4. 登录确认后移除两个初始化变量并重启。在“管理员账号”中给已有成员分配角色和独立密码。通过私密渠道分别交付初始密码，提醒本人到“个人中心”修改。旧登录凭证全部失效。
5. 换届时先新增接任超管，由接任者登录并停用或删除原账号。本人无法修改自己的角色、停用或删除自己。已停用账号仍保护对应成员，移除管理账号后才能删除成员。删除管理账号保留成员和操作记录。

### 发版检查

- 在副本上验证升级，核对 V1 四张表的字段、字符集与存储引擎。业务表需要支持行锁和事务的 InnoDB，成员姓名、部门与日志需要支持中文。V2 仅新增两张管理表。所有环境启动时均检查这两张表及查询所需的字段。
- 对照实际学期更新 `ATTENDANCE_TERM`、`ATTENDANCE_WEEK`、`ATTENDANCE_GRADE`，不要直接使用样例学期。多实例共用独立 JWT 密钥，先在单实例初始化超管，撤下初始化变量后再扩容。
- 核对 `ATTENDANCE_MAIL_TARGET` 对应学号、邮箱和角色。每周全员报表只发送给仍启用的超管或主席团成员。未指定、未授权或缺少成员资料时跳过。换届时应同步更新收件配置。
- 部署后验证超管登录、部长仅查看本部门、撤权后旧会话返回 401、成员编辑和导出，以及学生端全榜与签到。确认不混用新旧版本，旧版本仍读取历史角色和共享密码。
- 如果上线失败，先停写并保留升级后的数据副本，核对新增考勤后再决定回滚范围。若恢复旧版，须同步回退管理端并核对旧角色和凭据，避免恢复已撤销的授权。不要直接删除新表或覆盖上线后的签到记录。

### 权限与接口

| 新角色 | 业务范围 | 操作日志 | 管理账号 |
| --- | --- | --- | --- |
| 1 超级管理员 | 全部 | 全部 | 可管理其他账号 |
| 2 主席团 | 全部 | 全部 | 无 |
| 3 部门部长 | 指定部门 | 本人 | 无 |

部长的管理部门与个人所属部门独立，覆盖成员读写、导入、申诉、改时和导出。Excel 出现跨部门写入会整批回滚。申诉提醒发给该部门启用的部长，缺少部长时发给启用的主席团成员。部长不能修改管理员的姓名或邮箱。已删除但有考勤、排名或申诉历史的学号，须由主席团或超管复核恢复。

- `POST /api/user/login` 提交 `id` 和 `password`，后续请求带 `Authorization: Bearer <token>`。未登录或会话失效返回 HTTP 401，权限不足返回 HTTP 403。其他业务错误检查响应中的 `code`。
- `GET /api/admin/me` 查看当前账号。个人改密使用 `PUT /api/admin/password`，提交 `oldPassword` 和 `password`。
- `GET /api/admin/accounts` 列出账号，POST 同路径提交 `id, role, dept, password`。PUT 至 `/api/admin/accounts/{id}` 提交 `role, dept, enabled`，DELETE 同路径删除。PUT 至 `/api/admin/accounts/{id}/password` 提交新 `password`。角色、状态、密码变化后原会话失效。
- `GET /api/admin/logs` 和 `GET /api/admin/members` 使用 `page`、`size` 分页，每页最多 100 条，返回 `total` 和 `records`。成员支持按学号、姓名、部门、年级、位置、方向和 GitHub ID 筛选，编辑复用 `POST /api/user/addSingleUser`，表单传 `updateOnly=true` 时不会重建已删除成员。未传该参数的旧请求保留新增或更新行为。

### 学生端全员周榜

`GET /api/record/rank` 默认公开返回本学期本周时长大于零的所有在册成员，包含姓名、完整学号、部门、教室和时长。按时长降序、学号升序排序。学生端仍使用学号签到，部署时需考虑完整学号扩大公开范围的影响。

可选 `scope=freshman` 或 `scope=senior`。年级与当前年级相同为新人，较早为老人。排名与报表将 23 和 2023 视为同一入学年，成员资料本身保持原值。空年级和未来年级只出现在全榜，响应省略 `senior`。仍保留旧 `/api/record/topFive` 接口。

## 开发相关

### 运行用于测试的 mysql
```shell
docker run --detach --name mariadb -p 3306:3306 --env MARIADB_ROOT_PASSWORD=123456  mariadb:latest 
```

### 数据库初始化和旧库升级

签到和调整时长依赖 `attendance_rank` 的完整联合唯一索引。服务启动时只读检查索引，缺失或存在冲突时会停止启动。

- **空库**：创建数据库并配置 `DB_URL`、数据库账号和密码。首次启动设置环境变量 `FLYWAY_ENABLED=true`，由 Flyway 顺序执行 V1、V2 迁移。已经由 Flyway 管理的库可继续启用迁移。
- **已有数据且未接入 Flyway 的旧库**：显式设置 `FLYWAY_ENABLED=false`（dev 配置默认开启），避免直接套用建库脚本。停写并备份后，在实际业务库执行以下检查。

```sql
SHOW INDEX FROM attendance_rank;

SELECT user_id, week, term, COUNT(*) AS row_count
FROM attendance_rank
GROUP BY user_id, week, term
HAVING COUNT(*) > 1;
```

若查询返回重复记录，先依据考勤流水核账并人工处理，再次检查直到没有重复。不要直接求和或删除重复行。

若尚无仅包含 `user_id`、`week`、`term` 三个完整字段的唯一索引（列顺序、索引名不限），执行以下 SQL。

```sql
CREATE UNIQUE INDEX uk_rank_user_week_term ON attendance_rank (user_id, week, term);
```

再次执行 `SHOW INDEX FROM attendance_rank`，确认三列属于同一索引、`Non_unique = 0` 且 `Sub_part` 均为 NULL。若另有仅按 `(user_id, week)` 等字段唯一的旧约束，它可能使不同学期共用同一行。由数据库维护者确认依赖关系并替换冲突约束后再恢复服务。保留 `id` 主键。

### 编译命令： 
```shell
./gradlew bootJar
```

### 编译并打包 docker image
```shell
docker build -t kexie-attendance .
```


执行`docker image`即可看到镜像

### 

## API

所有的接口返回都长下面这个样子，其中`code`储存的是响应代码，`msg`储存的是响应消息

```json
{
    "data": xxx,
    "code": xxx,
    "msg": "xxx"
}
```

所有成功的返回值都是0，所有异常的返回值都是负数

注意，下面的所有学号姓名稍微经过了一定处理，如果你是大一的同学想借以该后端开发，我们非常欢迎哈哈哈，但是请选择正确的学号进行测试

----
### 签到
POST：`/api/user/signIn`
```json
{
    "userId":"190031022"
}
```
Response
```json
{
    "data": {
        "userId": 190031022,
        "userName": "唤雨考拉",
        "totalTime": "44.99",
        "week": 1
    },
    "code": 0,
    "msg": "签到成功"
}
```
如果重复签到
```json
{
    "code": -201,
    "msg": "不许重复签到"
}
```
---
### 签退
POST: `/api/user/signOut`
```json
{
    "userId":"190031022"
}
```
Response
```json
{
    "data": {
        "userId": 190031022,
        "userName": "唤雨考拉",
        "totalTime": "45.02",
        "accumulatedTime": "0.03",
        "week": 1
    },
    "code": 0,
    "msg": "签退成功"
}
```
如果没有签到
```json
{
    "code": -202,
    "msg": "宁没有签到噢"
}
```
---
### 获取有效排行榜前五
指如果前五有不是20级的成员，在多展示一位（最多展示10个人）

GET: `/api/record/topFive`

```json
{
    "data": [
        {
            "userId": 190030102,
            "userName": "路陈",
            "userDept": "多媒体部",
            "userLocation": "5108",
            "totalTime": "276.00",
            "week": 1
        },
        {
            "userId": 140040404,
            "userName": "Mensu",
            "userDept": "软件部",
            "userLocation": "5108",
            "totalTime": "100.38",
            "week": 1
        },
        {
            "userId": 190031022,
            "userName": "唤雨考拉",
            "userDept": "多媒体部",
            "userLocation": "5108",
            "totalTime": "45.02",
            "week": 1
        },
        {
            "userId": 190012536,
            "userName": "FengChe",
            "userDept": "硬件部",
            "userLocation": "5109",
            "totalTime": "1.00",
            "week": 1
        },
        {
            "userId": 190030907,
            "userName": "Legal",
            "userDept": "多媒体部",
            "userLocation": "5108",
            "totalTime": "0.06",
            "week": 1
        },
        {
            "userId": 1900SB106,
            "userName": "Yuxi",
            "userDept": "多媒体部",
            "userLocation": "5102",
            "totalTime": "0.00",
            "week": 1
        }
    ],
    "code": 0,
    "msg": "成功获取有效排行榜"
}
```

---

### 获取当前在线用户

GET: `/api/record/online`

```json
{
    "data": [
        {
            "userId": 190891226,
            "userName": "Xinjiang",
            "userDept": "多媒体部",
            "userLocation": "5108",
            "status": 0
        },
        {
            "userId": 190031022,
            "userName": "唤雨考拉",
            "userDept": "多媒体部",
            "userLocation": "5108",
            "status": 0
        }
    ],
    "code": 0,
    "msg": "成功获取在线用户列表"
}
```

---

### 获取某个用户是否在线

GET: `/api/record/online/{userId}`

例如：`/api/record/online/190031022`

```json
{
    "data": {
        "userId": 190031022,
        "userName": "唤雨考拉",
        "status": 0 //不在线
    },
    "code": 0,
    "msg": "成功获取用户在线状态"
}
```

```json
{
    "data": {
        "userId": 190012536,
        "userName": "FengChe",
        "start": "2020-10-30 11:27:01",
        "status": 1 // 在线
    },
    "code": 0,
    "msg": "成功获取用户在线状态"
}
```

---

### 获取某个人所有的签到记录（佛系接口，因为没有做分页，后期可能数据量巨大）==可以先不用理他==

GET: `/api/record/{userId}`

例如：`/api/record/190031022`

```json
{
    "data": [
        {
            "userId": 190031022,
            "userName": "唤雨考拉",
            "userDept": "多媒体部",
            "userLocation": "5108",
            "start": "2020-10-27 14:06:43",
            "status": "在线"
        },
        {
            "userId": 190031022,
            "userName": "唤雨考拉",
            "userDept": "多媒体部",
            "userLocation": "5108",
            "start": "2020-10-27 14:03:22",
            "end": "2020-10-27 14:05:09",
            "status": "已签退"
        },
        {
            "userId": 190031022,
            "userName": "唤雨考拉",
            "userDept": "多媒体部",
            "userLocation": "5108",
            "start": "2020-10-25 18:12:06",
            "end": "2020-10-26 15:29:37",
            "status": "已签退"
        },
        {
            "userId": 190031022,
            "userName": "唤雨考拉",
            "userDept": "多媒体部",
            "userLocation": "5108",
            "start": "2020-10-25 18:11:28",
            "end": "2020-10-27 14:03:13",
            "status": "已签退"
        },
        {
            "userId": 190031022,
            "userName": "唤雨考拉",
            "userDept": "多媒体部",
            "userLocation": "5108",
            "start": "2020-10-25 18:02:31",
            "end": "2020-10-25 18:11:27",
            "status": "被迫下线"
        },
        {
            "userId": 190031022,
            "userName": "唤雨考拉",
            "userDept": "多媒体部",
            "userLocation": "5108",
            "start": "2020-10-25 15:40:43",
            "end": "2020-10-25 18:02:29",
            "status": "已签退"
        },
        {
            "userId": 190031022,
            "userName": "唤雨考拉",
            "userDept": "多媒体部",
            "userLocation": "5108",
            "start": "2020-10-25 15:40:18",
            "end": "2027-02-27 06:40:18",
            "status": "已签退"
        }
    ],
    "code": 0,
    "msg": "成功获取个人数据"
}
```

---


### 用户数据导入

POST: `/api/user/import`

**注意**：formdata的名字为user



### 其他

如果学号不正确
```json
{
    "code": -203,
    "msg": "学号不存在"
}
```
如果非常不幸，遇见了我暂时想不到的错误
```json
{
    "code": -1,
    "msg": "Unknown exception"
}
```

