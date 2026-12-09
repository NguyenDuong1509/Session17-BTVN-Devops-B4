#!/bin/bash
# usage: load-test.sh <profile-args> <label>
JAR=storex-backend/target/storex-backend-0.0.1-SNAPSHOT.jar
echo "===== $2 ====="
(java -jar $JAR $1 > /dev/null 2>&1 &)
for i in $(seq 1 60); do curl -s localhost:8080/api/test/hello >/dev/null && break; sleep 1; done
echo "Logstash binh thuong : $(curl -s 'localhost:8080/api/load?lines=10000')"
docker compose pause logstash >/dev/null 2>&1
echo ">> Da pause Logstash (gia lap nghen)"
for n in 1 2 3; do
  echo "Lan $n /api/load?lines=10000: $(curl -s -m 20 -w ' | HTTP %{http_code}, %{time_total}s' 'localhost:8080/api/load?lines=10000')"
done
echo "/api/test/hello       : $(curl -s -m 20 -o /dev/null -w 'HTTP %{http_code}, %{time_total}s' localhost:8080/api/test/hello)"
docker compose unpause logstash >/dev/null 2>&1
echo ">> Da unpause Logstash"
sleep 3
powershell -c "Get-CimInstance Win32_Process -Filter \"Name='java.exe'\" | ? CommandLine -like '*storex-backend*' | % { Stop-Process -Id \$_.ProcessId -Force }"
