# TapData IoTDB 连接器

[English](README.md) | 中文

面向 [TapData Connectors](https://github.com/tapdata/tapdata-connectors) 的
Apache IoTDB sink 连接器。本项目是独立的社区集成，不是 TapData、Apache 软件基金会或
Timecho 的官方项目。

集成在本生态仓交付。模块路径 `connectors/iotdb-connector` 与上游布局保持一致，
便于后续复用，但当前 PLM/账本的交付方式是 `ecosystem-repo`，本次交付不包含上游
PR。详见 [docs/upstream-pr.md](docs/upstream-pr.md)。

## 兼容性

| 组件 | 目标 |
| --- | --- |
| TapData Connectors | 2026-12-16 检查的 `main@cccb1c6`；PDK API `2.0.11-SNAPSHOT` |
| Apache IoTDB | 已测试 `timestamp_precision=ms` 的 2.0.10 和 2.0.12；仅 Table 模型 |
| 时间精度 | 仅毫秒；`us`/`ns` 服务端会在初始化和连接测试中被拒绝 |
| 协议 | IoTDB JDBC/Thrift，默认端口 `6667`，`sql_dialect=table` |
| Java 客户端 | `org.apache.iotdb:iotdb-jdbc:2.0.10`（shade 打包，兼容 Java 8） |
| 构建 / 测试 | JDK 17、Maven 3.6+；连接器字节码目标为 Java 8 |

IoTDB 2.0.11+ 的 JDBC 客户端要求 JDK 17，因此本仓库固定使用兼容 Java 8 的
2.0.10 客户端，并同时测试 2.0.10 与 2.0.12 服务端。

## 新增内容

- 一个仅作 sink 的 TapData PDK 连接器（`@TapConnectorClass("iotdb-spec.json")`），
  将 TapData 插入事件写入预先创建的 IoTDB Table 模型表。
- 从 TapData 表结构显式解析 IoTDB TIME 列和 TAG 列；其余目标字段按普通
  Table 模型列写入。
- 只读元数据发现、表数量统计和连接测试（连接、版本、服务端时间精度、数据库访问，
  并明确提示连接测试不执行写权限检查）。
- 一个 shade 后的连接器 JAR，内置 IoTDB JDBC 客户端，TapData PDK API 保持
  `provided`。

第一版明确不提供建表、清表/删表、源端读取、流式/CDC 读取、更新处理、删除处理、
Tree 模型，也不自动创建数据库或表。

## 工作原理

TapData 通过 `writeRecord` 传入一批记录事件和目标 `TapTable`。连接器先校验整批
数据，解析配置的时间字段和 TAG 字段（字段名不区分大小写），再执行一条 prepared
`INSERT INTO "database"."table" ("time", ...) VALUES (?, ...)` 批处理。时间值按
Unix 毫秒写入，TAG 值不能为 null 或空字符串，整数在绑定前做精确范围检查。
`init` 和连接测试会检查服务端 `timestamp_precision`，并在写入任何批次前拒绝
`us`/`ns` 服务端：否则 2.0.10 JDBC 驱动会把毫秒值当成微秒/纳秒 tick 静默存储。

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

对于上表，应配置 `timeField=time`、`tagFields=[device, location]`。包含删除/更新
事件、缺少时间、缺少 TAG 或空 TAG 的批次会在准备第一条 JDBC 语句前失败。相同批次
重试不会产生重复行：相同时间和 TAG 会覆盖或合并 FIELD 值。
IoTDB 不提供跨 JDBC 批次的事务，因此批次可能在部分行已写入后失败。连接器会把
该批次报告为失败；整批重试在 TIME+TAG 行键层面是幂等的。

写入语义和组件边界见 [docs/architecture.md](docs/architecture.md)。

## 配置

### 连接

| 参数 | 必填 | 说明 |
| --- | --- | --- |
| 地址 | 是 | IoTDB 主机名或 IP 地址 |
| 端口 | 是 | IoTDB JDBC/Thrift 端口，默认 `6667` |
| 数据库 | 是 | 预先创建的 Table 模型数据库；同时作为 schema 限定名 |
| 账号 | 是 | IoTDB 用户 |
| 密码 | 否 | IoTDB 密码 |

### 节点

| 参数 | 必填 | 说明 |
| --- | --- | --- |
| 时间字段 | 是 | 映射到 IoTDB TIME 列的 TapData 字段。不能为空。支持 Unix 毫秒、Java 日期时间值和 ISO-8601 字符串。 |
| TAG 字段 | 是 | 一个或多个映射到 IoTDB TAG 列的 TapData 字段。值不能为 null 或空字符串。 |

目标表名取自 `TapTable` 的 id。节点级参数应用于任务中的每张表，字段必须存在于
目标 `TapTable` 中（名称匹配不区分大小写）。只写入目标 `TapTable` 中的字段，
缺失的非关键字段写为 SQL NULL。

时间值按毫秒精度写入。不带时区的字符串时间按 UTC 解释。支持 IoTDB 的 `BOOLEAN`、
`INT32`、`INT64`、`FLOAT`、`DOUBLE`、`STRING`、`TEXT`、`BLOB`、`TIMESTAMP` 和
`DATE` 目标类型；整数转换会拒绝带小数或超出范围的值。

## 构建、测试与打包

前置条件：JDK 17、Maven 3.6+，并可访问 Maven Central 与
`connectors/pom.xml` 中配置的 TapData 公共 Nexus 仓库。

```bash
# 单元测试（38 项，不需要数据库）
mvn -B -f connectors/pom.xml -pl iotdb-connector -am test

# 测试并生成 shade JAR
mvn -B -f connectors/pom.xml -pl iotdb-connector -am package

# 便捷脚本
bash scripts/verify.sh
pwsh scripts/verify.ps1
```

打包后的 JAR：

```text
connectors/iotdb-connector/target/iotdb-connector-v1.0-SNAPSHOT-<timestamp>.jar
```

使用 TapData 部署环境自带的 `pdk-deploy.jar` 注册：

```bash
java -jar pdk-deploy.jar register \
  -u admin@admin.com -p <password> -t http://127.0.0.1:3030 \
  connectors/iotdb-connector/target/iotdb-connector-v1.0-SNAPSHOT-*.jar
```

### 真实 IoTDB 集成测试

六项 `IoTDBConnectorIT` 集成测试需要手动开启，默认 Surefire 测试规则不会执行。
设置 `IOTDB_IT_HOST`（以及可选的 `IOTDB_IT_PORT`，默认 `6667`）后运行：

```bash
IOTDB_IT_HOST=127.0.0.1 IOTDB_IT_PORT=16667 \
  mvn -B -f connectors/pom.xml -pl iotdb-connector -am \
  -Dtest=IoTDBConnectorIT test
```

测试覆盖真实 IoTDB 2.x 服务端下两台设备同毫秒写入、相同批次重试、空 TAG 和删除
事件拒绝、元数据发现和连接测试项、全部支持的 Table 模型类型、缺失字段写 SQL
NULL、非 UTC 主机时区，以及故障注入造成 JDBC 批次部分写入后的整批重试。

两项 `IoTDBPrecisionIT` 验证 `us`/`ns` 服务端会在初始化和连接测试中被拒绝。设置
`IOTDB_IT_US_HOST` 和/或 `IOTDB_IT_NS_HOST`（以及可选的 `IOTDB_IT_US_PORT` /
`IOTDB_IT_NS_PORT`）。测试用服务端的启动命令与完整验证记录见
[docs/verification.md](docs/verification.md)。

## 仓库结构

```text
connectors/
├── pom.xml                 # 生态仓独立构建父 POM
└── iotdb-connector/        # 连接器模块，路径与上游布局一致
docs/                       # 架构、上游说明、验证记录
scripts/                    # 本地验证脚本
.github/workflows/ci.yml
```

`connectors/iotdb-connector` 镜像上游连接器的模块路径和父坐标。
独立父 POM 只用于让本仓库无需 TapData monorepo 其余部分即可构建。

## 限制

- 仅支持插入事件。更新和删除事件会使当前批次失败，不会被静默丢弃。
- 仅支持 IoTDB 2.x 的 Table 模型，不支持 Tree 模型。
- 目标数据库和目标表必须已经存在。
- 服务端必须使用 `timestamp_precision=ms`；`us`/`ns` 会被拒绝。
- 节点上的 `timeField` 与 `tagFields` 对任务中的每张表都生效。
- 本版本不暴露自定义 JDBC 参数或 TLS 选项。
- 连接测试不会实际执行写权限检查，因为连接器不会创建测试表或测试行。
- JDBC 批次没有事务；重试依赖 TIME+TAG 行键幂等性。
- 写路径使用一条延迟打开的 JDBC 连接并串行执行写批次；元数据和连接测试使用短连接。

## 许可证

Apache License 2.0。见 [LICENSE](LICENSE)、[NOTICE](NOTICE) 和
[THIRD_PARTY.md](THIRD_PARTY.md)。
