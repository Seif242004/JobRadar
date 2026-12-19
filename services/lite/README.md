# lite

All ten Spring Boot services and the gateway in **one Java process**, for hosts with very little
memory. This is what runs online: the free Render web service serves the API from it, and the hourly
GitHub Actions job runs it in refresh mode to read job sources. See
[21 · Free split deploy](../../docs/v2/21-free-split-deploy.md).

- `LiteLauncher` starts each service as its own Spring context, in order (identity first, the gateway
  last), each with its own database schema.
- Kafka is replaced by an in-process event bus; events still leave through each service's
  transactional outbox, so nothing changes inside the services.
- `RefreshPass` and `CatchUp` run the refresh mode (`JOBRADAR_MODE=refresh`): start every due
  source, wait until matching and alerts have caught up, then exit within a time budget.
- `run.sh` sizes the JVM for a 512 MB host; the image records a class-data archive so start-up is faster.

```bash
./mvnw -pl services/lite -am verify -Pfast                       # tests
./mvnw -B -ntp -Pfast -DskipTests -pl services/lite -am package   # the jar
docker build -t jobradar-lite services/lite                       # the image Render runs
```
