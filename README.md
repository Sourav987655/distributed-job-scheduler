# distributed-job-scheduler

A background job queue I built to learn how systems like Sidekiq or Quartz avoid running the same
job twice when several instances share one database. Spring Boot 3, JPA, PostgreSQL.

You can start as many instances as you like. They all poll the same `jobs` table, and each job
runs on exactly one worker at a time.

## How it works

- **Claiming:** a worker claims a batch with one `UPDATE ... WHERE status = 'QUEUED'`. If two
  workers race for the same row, the loser updates zero rows and moves on. No lock service.
- **Leases:** a claimed job has a lease that a heartbeat keeps extending. If a worker dies, the
  lease expires and a reaper puts the job back in the queue.
- **Fencing:** a job's result is only written if the worker's claim token still matches, so a
  stalled worker that wakes up late can't overwrite anything.
- **Retries:** exponential backoff with jitter. After `maxAttempts` the job goes to `DEAD`, and
  you can replay it through the API.
- **Idempotent submit:** send an `idempotencyKey` and a retried request returns the same job.
- **Cron:** schedules advance `next_fire_at` with a compare-and-set, so only one instance fires
  each tick.

Delivery is at-least-once. If a worker finishes a job and dies before saving the result, the job
runs again, so handlers should be safe to repeat.

## Run

IntelliJ: open `pom.xml` and run `JobSchedulerApplication`. It uses in-memory H2, nothing to install.

Two instances on PostgreSQL:

```bash
docker compose up --build   # http://localhost:8081 and http://localhost:8082
```

Tests: `mvn test`

## API

```bash
# submit
curl -X POST localhost:8080/api/jobs -H 'Content-Type: application/json' \
  -d '{"type":"ECHO","payload":{"hello":"world"},"priority":5}'

# delayed, idempotent
curl -X POST localhost:8080/api/jobs -H 'Content-Type: application/json' \
  -d '{"type":"ECHO","delaySeconds":30,"idempotencyKey":"invoice-42"}'

# always fails: watch it retry, then land in the dead-letter queue
curl -X POST localhost:8080/api/jobs -H 'Content-Type: application/json' \
  -d '{"type":"FLAKY","payload":{"failureRate":1.0},"maxAttempts":3}'

curl localhost:8080/api/jobs/<id>
curl "localhost:8080/api/jobs?status=RUNNING"
curl localhost:8080/api/jobs/dead-letter
curl -X POST localhost:8080/api/jobs/<id>/retry
curl -X POST localhost:8080/api/jobs/<id>/cancel
curl localhost:8080/api/stats

# cron (6 fields, UTC): every 10 seconds
curl -X POST localhost:8080/api/schedules -H 'Content-Type: application/json' \
  -d '{"name":"demo","cron":"*/10 * * * * *","jobType":"ECHO"}'
```

Metrics are at `/actuator/prometheus`.

To see crash recovery: start the compose stack, submit a few `SLEEP` jobs, run
`docker compose kill app1`, and wait for the 30s lease to expire. The other instance finishes them.

## Adding a job type

Implement `JobHandler` and mark it `@Component`:

```java
@Component
public class SendEmailHandler implements JobHandler {
    public String type() { return "SEND_EMAIL"; }
    public String handle(JobContext ctx) { /* do the work */ return "sent"; }
}
```

## Limitations

- Polling the database won't scale like Kafka or RabbitMQ. For heavy load I'd switch the claim
  query to `FOR UPDATE SKIP LOCKED` or move to a real broker.
- A running job can't be cancelled, only queued ones.
- No auth on the API.

## License

MIT, see [LICENSE](LICENSE).
