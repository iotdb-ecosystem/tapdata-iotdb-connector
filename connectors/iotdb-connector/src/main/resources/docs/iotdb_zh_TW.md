## 支援的版本

透過 IoTDB JDBC 驅動支援 Apache IoTDB 2.0.x 的 Table 模型，已使用 IoTDB 2.0.10
測試。不支援 Tree 模型。

連接器使用 `jdbc:iotdb://<host>:<port>?sql_dialect=table`，預設
IoTDB Thrift/JDBC 連接埠為 `6667`。伺服器必須設定為 `timestamp_precision=ms`。
設定為 `us` 或 `ns` 的伺服器會在初始化與連線測試中被拒絕，且不會寫入任何資料，
因為本版本不做其他精度的時間換算。

## 準備

連接器只做插入寫入，不會建立資料庫或資料表。開始任務前請先建立資料庫與目標資料表，
並明確設定 TIME 與 TAG 欄位對應：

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

## 連線設定

| 參數 | 說明 |
| --- | --- |
| 位址 | IoTDB 主機名稱或 IP 位址。 |
| 連接埠 | IoTDB JDBC/Thrift 連接埠，預設 `6667`。 |
| 資料庫 | 已存在的 Table 模型資料庫，會作為每條 INSERT 的 schema 限定名稱。 |
| 帳號 / 密碼 | IoTDB 登入憑證。帳號需要中繼資料讀取權限以及目標資料表的插入權限。 |

## 節點設定

| 參數 | 說明 |
| --- | --- |
| 時間欄位 | 對應到 IoTDB TIME 欄位的 TapData 欄位。不可為空。值必須是 Unix 毫秒時間戳或 ISO-8601 時間格式。 |
| TAG 欄位 | 一個或多個對應到 IoTDB TAG 欄位的 TapData 欄位。TAG 值不可為 null 或空字串；TAG 與時間欄位共同組成 IoTDB 列鍵。 |

## 寫入語意

- 僅接受 TapData 插入事件。更新與刪除事件會使目前批次失敗，不會被默默丟棄，也不會被轉換成插入。
- 建立第一條 JDBC 語句前會完成整批資料的驗證。
- IoTDB 不提供跨 JDBC 批次的事務；若批次在部分列已寫入後失敗，該批次會被回報為
  失敗。整批重試在 TIME+TAG 列鍵層面是冪等的。
- 相同時間與 TAG 的寫入會覆寫或合併對應的 FIELD 值，不會產生第二列；因此同一批資料重試在列鍵層面是安全的。
- 連接器不提供清表、刪表、建表能力，也不提供串流讀取或來源端讀取能力。

## 支援的類型

`BOOLEAN`、`INT32`、`INT64`、`FLOAT`、`DOUBLE`、`STRING`、`TEXT`、`BLOB`、
`TIMESTAMP` 和 `DATE`。

整數轉換是精確的：含小數或超出範圍的值會報錯，不會被截斷。`FLOAT` 和 `DOUBLE`
拒絕無限值。

## 限制

- 不實作來源端讀取、CDC 和 Tree 模型。
- 目標資料庫與目標資料表必須已存在。
- 時間欄位以毫秒精度寫入。
- 不含時區的字串時間以 UTC 解釋。
