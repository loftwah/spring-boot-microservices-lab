# Linkarooie analytics worker

[Story 06](../../docs/stories/06-analytics-pipeline.md) · [Academy contract](https://github.com/loftwah/depot-educator-lab/issues/74)

Kafka deliveries can repeat. With synthetic deliveries A, A, B for Fern, the daily profile total must be 2. Moss has its own A and must stay at 1. The worker inserts each tenant/event pair once and increments the tenant/profile/day total in the same Postgres transaction only when that insert succeeds.

## Replay from a clean checkout

Prerequisites are JDK 21 and a running Docker daemon. The Gradle 9.4.1 wrapper, Kafka 4.1.2 and Postgres 16 images may download on the first run. Testcontainers uses disposable databases and dynamically mapped ports. It cleans up after each execution. Allow a minute for the first download and startup.

```sh
cd services/linkarooie-analytics-worker
./gradlew test --rerun-tasks --console=plain
```

Use a disposable checkout to recreate the failure. Run these commands from the repository root. Apply the patch, run the exact same test, then reverse the patch and rerun it. An interrupted run can be reset with the reverse command alone.

```sh
git apply services/linkarooie-analytics-worker/duplicate-count.patch
(cd services/linkarooie-analytics-worker && ./gradlew test --rerun-tasks --console=plain)
git apply -R services/linkarooie-analytics-worker/duplicate-count.patch
(cd services/linkarooie-analytics-worker && ./gradlew test --rerun-tasks --console=plain)
```

| Case | Stored Fern IDs | Fern count | Moss count | Expected exit |
| --- | --- | --- | --- | --- |
| Seeded fault | A, B | 3 | 1 | 1 |
| Repaired | A, B | 2 | 1 | 0 |
| Transfer, another distinct delivery with otherwise identical attributes | A, B, C | 3 | 1 | 0 |

The verifier waits for Kafka's committed offset before reading the stored IDs and materialised daily count. The JSONL fixture is `src/test/resources/deliveries.jsonl`. To run the worker outside the test, point `SPRING_KAFKA_BOOTSTRAP_SERVERS`, `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME` and `SPRING_DATASOURCE_PASSWORD` at disposable supporting services with the topic `linkarooie.analytics.events.v1`, then run `./gradlew bootRun` here. The replay exercises Kafka, the worker, Postgres storage and the daily aggregate. Redis counters and the HTTP API remain subsequent story work.
