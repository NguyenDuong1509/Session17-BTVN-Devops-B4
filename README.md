# Session 17 - Bài tập 4: Phân tích và sửa lỗi Lost Log khi Logstash nghẽn

## 1. Phân tích: vì sao appender TCP đồng bộ làm chậm ứng dụng chính?

Cấu hình cũ:
```xml
<appender name="LOGSTASH" class="net.logstash.logback.appender.LogstashTcpSocketAppender">
    <destination>logstash:5000</destination>
    <encoder class="net.logstash.logback.encoder.LogstashEncoder"/>
</appender>
```
Logback gọi appender **ngay trên thread đang xử lý request** (thread `http-nio-8080-exec-*` của Tomcat).
Khi appender gửi log qua mạng mà không có hàng đợi đủ lớn ở giữa:

1. Đợt Sale sinh 10.000 log/s, Logstash xử lý không kịp → không đọc kịp dữ liệu từ socket.
2. TCP receive buffer phía Logstash đầy → TCP send buffer phía ứng dụng đầy (cơ chế back-pressure của TCP).
3. Lệnh ghi socket bị **block**, buffer nội bộ của appender cũng đầy → `log.info(...)` phải **chờ**.
4. Thread Tomcat bị giữ lại chỉ để chờ ghi log → thread pool cạn dần → request mới xếp hàng → **Timeout**, toàn bộ hệ thống bị gián đoạn dù logic nghiệp vụ không lỗi.

Nói cách khác: tốc độ của ứng dụng bị trói chặt vào tốc độ của Logstash. Một hệ thống phụ (log) làm sập hệ thống chính.

## 2. Cách sửa: thêm hàng đợi bất đồng bộ (`AsyncAppender`)

`storex-backend/src/main/resources/logback-spring.xml`:
```xml
<!-- Appender TCP thật sự gửi log (chạy ở worker thread riêng của AsyncAppender) -->
<appender name="LOGSTASH" class="net.logstash.logback.appender.LogstashTcpSocketAppender">
    <destination>${LOGSTASH_DESTINATION}</destination>
    <connectionTimeout>2 seconds</connectionTimeout>
    <writeTimeout>5 seconds</writeTimeout>
    <reconnectionDelay>5 seconds</reconnectionDelay>
    <keepAliveDuration>1 minute</keepAliveDuration>
    <encoder class="net.logstash.logback.encoder.LogstashEncoder">
        <customFields>{"app_name":"${APP_NAME}","env":"dev"}</customFields>
    </encoder>
</appender>

<!-- Hàng đợi bất đồng bộ -->
<appender name="ASYNC_LOGSTASH" class="ch.qos.logback.classic.AsyncAppender">
    <queueSize>10000</queueSize>
    <discardingThreshold>0</discardingThreshold>
    <neverBlock>true</neverBlock>
    <includeCallerData>false</includeCallerData>
    <maxFlushTime>5000</maxFlushTime>
    <appender-ref ref="LOGSTASH"/>
</appender>

<root level="INFO">
    <appender-ref ref="CONSOLE"/>
    <appender-ref ref="ASYNC_LOGSTASH"/>
</root>
```

| Tham số | Ý nghĩa |
|---|---|
| `queueSize=10000` | Sức chứa hàng đợi trong RAM, đủ hấp thụ đợt burst ~10.000 log/s |
| `discardingThreshold=0` | Không chủ động bỏ log INFO/DEBUG khi queue còn 20% (mặc định của Logback) |
| `neverBlock=true` | **Quan trọng nhất**: queue đầy thì bỏ log thay vì block thread nghiệp vụ |
| `includeCallerData=false` | Không lấy class/method/line gọi log (tốn CPU) |
| `maxFlushTime=5000` | Khi tắt ứng dụng, chờ tối đa 5s để đẩy nốt log còn trong queue |
| `connectionTimeout` / `writeTimeout` | Không để kết nối / ghi socket treo vô hạn khi Logstash chậm |

Luồng mới: `thread request → log.info() → đẩy vào queue (vài micro giây) → trả về ngay`;
một worker thread riêng lấy log từ queue và gửi TCP tới Logstash.

### Bổ sung phía Logstash: Persistent Queue (`docker-compose.yml`)
```yaml
logstash:
  environment:
    - QUEUE_TYPE=persisted
    - QUEUE_MAX_BYTES=1gb
  volumes:
    - ls-data:/usr/share/logstash/data
```
Logstash đệm event xuống đĩa thay vì RAM, nên khi Elasticsearch chậm hoặc Logstash restart thì log đã nhận không bị mất.
Ngoài ra pipeline bỏ output `stdout` để Logstash không tốn thêm thời gian in ra console khi tải cao.

## 3. Kiểm chứng

Profile `sync-demo` trong `logback-spring.xml` giữ lại cấu hình cũ (gọi TCP trực tiếp, buffer nhỏ, `appendTimeout=-1` = block khi đầy) để tái hiện lỗi.
Script `scripts/load-test.sh` chạy ứng dụng, gọi API `GET /api/load?lines=10000` (1 request sinh 10.000 log),
sau đó **`docker compose pause logstash`** để giả lập Logstash nghẽn hoàn toàn và gọi lại.

```bash
docker compose up -d
cd storex-backend && mvn -DskipTests package && cd ..
bash scripts/load-test.sh "--spring.profiles.active=sync-demo" "TRUOC"
bash scripts/load-test.sh "" "SAU"
```
(Script dừng ứng dụng bằng PowerShell, viết cho Windows/Git Bash.)

### Kết quả đo thực tế
**Trước** (gọi TCP trực tiếp):
```
Logstash binh thuong : {"lines":10000,"elapsedMs":581}
>> Da pause Logstash (gia lap nghen)
Lan 1 /api/load?lines=10000: {"lines":10000,"elapsedMs":172} | HTTP 200, 0.178790s
Lan 2 /api/load?lines=10000:  | HTTP 000, 20.002531s     <- request treo, curl timeout 20s
Lan 3 /api/load?lines=10000:  | HTTP 000, 20.007264s
/api/test/hello       : HTTP 000, 20.008347s             <- API khong ghi nhieu log cung bi treo
```
**Sau** (AsyncAppender, `neverBlock=true`):
```
Logstash binh thuong : {"elapsedMs":416,"lines":10000}
>> Da pause Logstash (gia lap nghen)
Lan 1 /api/load?lines=10000: {"elapsedMs":187,"lines":10000} | HTTP 200, 0.213735s
Lan 2 /api/load?lines=10000: {"elapsedMs":99,"lines":10000} | HTTP 200, 0.105176s
Lan 3 /api/load?lines=10000: {"elapsedMs":60,"lines":10000} | HTTP 200, 0.066025s
/api/test/hello       : HTTP 200, 0.008009s
```
→ Ứng dụng **không bị block** thread xử lý chính khi Logstash chậm; log được đẩy vào hàng đợi bất đồng bộ.

Khi Logstash hoạt động bình thường: gửi 3 × 10.000 log qua AsyncAppender, Elasticsearch nhận đủ **30.000/30.000** log (không mất dòng nào).

## 4. Đánh đổi cần biết
`neverBlock=true` ưu tiên **sự sống của ứng dụng** hơn log: nếu Logstash nghẽn lâu đến mức queue 10.000 phần tử đầy, các log mới sẽ bị bỏ.
Để giảm mất log hơn nữa có thể:
- Tăng `queueSize` (đổi lấy RAM).
- Bật Persistent Queue cho Logstash (đã cấu hình ở trên), scale thêm Logstash.
- Ghi log ra file JSON rồi dùng Filebeat đọc file, hoặc đặt Kafka/Redis làm buffer trung gian giữa ứng dụng và Logstash.
