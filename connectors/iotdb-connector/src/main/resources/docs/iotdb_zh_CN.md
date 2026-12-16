## 支持的版本

通过 IoTDB JDBC 驱动支持 Apache IoTDB 2.0.x 的 Table 模型，已使用 IoTDB 2.0.10
测试。不支持 Tree 模型。

连接器使用 `jdbc:iotdb://<host>:<port>?sql_dialect=table`，默认
IoTDB Thrift/JDBC 端口为 `6667`。服务端必须配置为 `timestamp_precision=ms`。
配置为 `us` 或 `ns` 的服务端会在初始化和连接测试中被拒绝，不会写入任何数据，
因为本版本不做其他精度的时间换算。

## 准备

连接器只做插入写入，不会创建数据库或表。开始任务前请先创建数据库和目标表，并显式
配置 TIME 和 TAG 字段映射：

```sql
CREATE DATABASE IF NOT EXISTS "demo";
USE "demo";
CREATE TABLE IF NOT EXISTS "readings" (
  "time" TIMESTAMP TIME,
  "device" STRING TAG,
  "location" STRING TAG,
  "temperature" DOUBLE FIELD,
  "note" STRING FIELD
);
```

## 连接配置

| 参数 | 说明 |
| --- | --- |
| 地址 | IoTDB 主机名或 IP 地址。 |
| 端口 | IoTDB JDBC/Thrift 端口，默认 `6667`。 |
| 数据库 | 已存在的 Table 模型数据库，会作为每条 INSERT 的 schema 限定名。 |
| 账号 / 密码 | IoTDB 登录凭据。账号需要元数据读取权限以及目标表的插入权限。 |

## 节点配置

| 参数 | 说明 |
| --- | --- |
| 时间字段 | 映射到 IoTDB TIME 列的 TapData 字段。不能为空。值必须是 Unix 毫秒时间戳或 ISO-8601 时间格式。 |
| TAG 字段 | 一个或多个映射到 IoTDB TAG 列的 TapData 字段。TAG 值不能为 null 或空字符串；TAG 与时间字段共同组成 IoTDB 行键。 |

## 写入语义

- 仅接受 TapData 插入事件。更新和删除事件会使当前批次失败，不会被静默丢弃，也不会被转换成插入。
- 在创建第一条 JDBC 语句前会完成整批数据的校验。
- IoTDB 不提供跨 JDBC 批次的事务；若批次在部分行已写入后失败，该批次会被报告为
  失败。整批重试在 TIME+TAG 行键层面是幂等的。
- 相同时间与 TAG 的写入会覆盖或合并对应的 FIELD 值，不会产生第二行；因此同一批数据重试在行键层面是安全的。
- 连接器不提供清表、删表、建表能力，也不提供流式读取或源端读取能力。

## 支持的类型

`BOOLEAN`、`INT32`、`INT64`、`FLOAT`、`DOUBLE`、`STRING`、`TEXT`、`BLOB`、
`TIMESTAMP` 和 `DATE`。

整数转换是精确的：带小数或超出范围的值会报错，不会被截断。`FLOAT` 和 `DOUBLE`
拒绝无穷值。

## 限制

- 不实现源端读取、CDC 和 Tree 模型。
- 目标数据库和目标表必须已存在。
- 时间字段按毫秒精度写入。
- 不带时区的字符串时间按 UTC 解释。
