# Third-party components

The connector JAR is packaged with Maven Shade. The following components are
included in the shaded JAR. Their own license and notice resources remain in
their upstream artifacts.

| Component | Version | License |
| --- | --- | --- |
| Apache IoTDB Java client (`org.apache.iotdb:iotdb-jdbc` and transitive IoTDB modules) | 2.0.10 | Apache-2.0 |
| Apache TsFile (`org.apache.tsfile:common`, `org.apache.tsfile:tsfile`) | 2.3.1 | Apache-2.0 |
| Apache Thrift (`org.apache.thrift:libthrift`) | 0.14.1 | Apache-2.0 |
| ANTLR 4 runtime | 4.9.3 | BSD-3-Clause |
| snappy-java | 1.1.10.5 | Apache-2.0 |
| zstd-jni | 1.5.6-3 | BSD-2-Clause |
| lz4-java | 1.10.1 | Apache-2.0 |
| XZ for Java | 1.10 | 0BSD |

`org.slf4j:slf4j-api` is a compile dependency for the IoTDB client but its
classes are excluded from the shaded JAR; TapData supplies the SLF4J API at
runtime. OSGi and Pax JDBC helper artifacts pulled by the IoTDB client are
also excluded from the connector's dependency set because the connector uses
plain JDBC.

TapData PDK API artifacts (`io.tapdata:tapdata-pdk-api` and
`io.tapdata:tapdata-api`) are `provided` dependencies and are not included in
the connector JAR.
