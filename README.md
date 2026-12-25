# 科协签到系统api文档

这是一个面向桂林电子科技大学三院科协的签到系统（后端部分）

## 开发相关

### 运行用于测试的 mysql
```shell
docker run --detach --name mariadb -p 3306:3306 --env MARIADB_ROOT_PASSWORD=123456  mariadb:latest 
```

### 数据库初始化和旧库升级

签到和调整时长依赖 `attendance_rank` 的完整联合唯一索引。服务启动时只读检查索引，缺失或存在冲突时会停止启动。

- **空库**：创建数据库并配置 `DB_URL`、数据库账号和密码。首次启动设置环境变量 `FLYWAY_ENABLED=true`，由 Flyway 执行 `V1__init_schema.sql`。已经由 Flyway 管理的库可继续启用迁移。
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

