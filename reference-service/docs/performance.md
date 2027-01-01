# Performance

One set of load tests of the reference service on one developer machine. The figures show how this setup behaved on
that day. They are not a capacity statement: the machine was busy with other work, see [Limits](#limits).

## Result

- 50 orders per second (200 requests per second) ran three times with no failed request and no dropped iteration. The
  median run by p99 had p50 4.8 ms and p99 34 ms.
- 100 orders per second (400 requests per second) is not established as sustained: of two runs, one dropped 197
  iterations with a p99 of 598 ms, the other dropped none with a p99 of 60 ms. No higher rate was tried.

## Command and scenario

From `reference-service`, with a fresh stack for every run:

```bash
docker compose down --volumes
docker compose up --build --detach --wait
docker compose run --rm -e RATE=50 -e DURATION=2m -e WARMUP=30s load-test
```

[`load/orders.js`](../load/orders.js) starts `RATE` iterations per second, however long the service takes. An iteration
places an order, reads it, pays it and reads the payment, so four requests. The warm-up of 30 seconds runs at the same
rate, then the measured phase of 2 minutes.

## Figures

Requests per second is the number of requests of the measured phase divided by its 120 seconds. k6 gives no percentiles
over all requests of the measured phase alone, so the percentiles of this table **include the warm-up**.

| Orders/s | Run | Requests/s | p50 ms | p90 ms | p95 ms | p99 ms | Failed requests | Dropped iterations (measured phase) |
|---------:|----:|-----------:|-------:|-------:|-------:|-------:|----------------:|------------------------------------:|
|       50 |   1 |        200 |    4.2 |    9.7 |     17 |     47 |               0 |                                   0 |
|       50 |   2 |        200 |    4.8 |     19 |     23 |     34 |               0 |                                   0 |
|       50 |   3 |        200 |    4.0 |     15 |     18 |     25 |               0 |                                   0 |
|      100 |   1 |        393 |    6.2 |    112 |    243 |    598 |               0 |                                 197 |
|      100 |   2 |        400 |    5.3 |     16 |     23 |     60 |               0 |                                   0 |

Over the three runs at 50 orders per second p99 ranged from 25 to 47 ms and p50 from 4.0 to 4.8 ms. The two runs at 100
orders per second differ tenfold in p99.

Measured phase only, per request, as p50 / p90 / p95 / p99 in milliseconds:

| Request        | 50, run 1             | 50, run 2            | 50, run 3            | 100, run 1            | 100, run 2            |
|----------------|-----------------------|----------------------|----------------------|-----------------------|-----------------------|
| `place_order`  | 5.3 / 16 / 28 / 61    | 13 / 23 / 27 / 46    | 8.4 / 17 / 19 / 33   | 18 / 198 / 377 / 986  | 10 / 25 / 38 / 87     |
| `read_order`   | 1.7 / 2.0 / 2.1 / 4.4 | 1.5 / 1.9 / 2.1 / 4.2 | 1.5 / 1.9 / 2.0 / 2.3 | 1.6 / 104 / 271 / 697 | 1.6 / 2.0 / 3.1 / 24 |
| `pay_order`    | 6.1 / 15 / 25 / 57    | 13 / 23 / 26 / 42    | 9.2 / 16 / 19 / 29   | 15 / 142 / 310 / 614  | 11 / 23 / 33 / 72     |
| `read_payment` | 2.0 / 2.3 / 2.4 / 4.5 | 1.8 / 2.3 / 2.4 / 5.1 | 1.7 / 2.2 / 2.3 / 3.2 | 1.8 / 75 / 200 / 406 | 1.8 / 2.3 / 3.6 / 22 |

Events waiting in the outbox (`outbox.events.pending`, read from Prometheus through Grafana, one sample every 5
seconds):

| Orders/s | Run | Largest sample | When k6 returned | Empty after at most |
|---------:|----:|---------------:|-----------------:|--------------------:|
|       50 |   1 |            153 |               99 |                 7 s |
|       50 |   2 |            161 |               67 |                 8 s |
|       50 |   3 |            153 |               45 |                 7 s |
|      100 |   1 |            308 |              295 |                 3 s |
|      100 |   2 |            311 |              209 |                 7 s |

No container restarted or was killed in any run: all were still up and healthy afterwards.

## Bottlenecks

Each entry says what was measured and what is only inferred. Fixes are not part of these tests.

1. **Requests wait before they reach the database.** *Measured* in the first run at 100 orders per second: the 99th
   percentile of the database statement spans was 2 ms or less, that of the server spans 0.5 to 1.1 s. In one slow
   payment the first statement started 548 ms into a request of 593 ms, in one slow read of a payment 587 ms into
   588 ms. In the second run the statement spans were again 2 ms or less and the server spans at most 91 ms.
   *Inferred*: candidates are the wait for one of the 10 connections of the pool (`ReferenceApplication.poolConfig`
   keeps the default size), the commit, which has no span, a garbage collection pause or a lack of CPU. No run tells
   them apart.
2. **The consumer falls behind the relay at 100 orders per second.** *Measured*: in slow payment traces of the first
   run the event was published about 1.6 s after the request started but processed only 14.8 s after it. In 500 sampled
   traces of the second run the time from request to processed event had a median of 6.6 s and a maximum of 8.9 s. At
   50 orders per second (500 sampled traces each of runs 2 and 3) the median was about 0.9 s and the maximum 1.8 s.
   *Inferred* from `CustomerSpendConsumer`: it handles one record at a time, each in its own database transaction.
3. **The idempotency store is too small for this load.** *Inferred* from the limit of 10 000 entries and the request
   counts: a run at 50 orders per second sends about 15 000 POST requests with distinct keys, so keys are evicted long
   before their 24 hours. No effect on latency was measured.

Checked and not seen as a limit at these rates:

- The outbox relay, one relay publishing batches of 100: the backlog stayed at 311 events or less and was empty within
  seconds after the load (*measured*).
- Spans: the batch span processor reported none dropped (*measured*).

## Environment

|                   |                                                                                   |
|-------------------|-----------------------------------------------------------------------------------|
| Commit            | `498f5e844b2e`                                                                    |
| CPU               | Intel Core i7-13700F, 16 cores, 24 threads                                        |
| Memory            | 64 GB                                                                             |
| Operating system  | Windows 11 Pro 10.0.26300                                                         |
| Docker            | Docker Desktop, engine 29.9.2, linux/amd64, 24 CPUs and 19.5 GiB for containers   |
| Compose           | 5.6.1                                                                             |
| Service           | Eclipse Temurin 21.0.13.1_2 JRE (Alpine), memory limit 1 GiB, `MaxRAMPercentage=75` |
| Garbage collector | not read from the running JVM; by the HotSpot default below 1792 MB it is Serial (*inferred*) |
| Other images      | `postgres:18.7-alpine`, `apache/kafka:4.4.0`, `grafana/otel-lgtm:0.44.0`, `grafana/k6:2.4.0` |

## Limits

- The load generator, Grafana with its stores, Postgres, Kafka and the service share one machine.
- The machine was running unrelated builds and tests during every run. Total CPU use of the machine, sampled before each
  run and 90 seconds into it:

  | Run        | Before | During |
  |------------|-------:|-------:|
  | 50, run 1  |   85 % |   88 % |
  | 50, run 2  |   39 % |   52 % |
  | 50, run 3  |   74 % |   12 % |
  | 100, run 1 |   63 % |   60 % |
  | 100, run 2 |   57 % |   62 % |

  These are two samples per run, not an average. The load during the first run at 100 orders per second was not visibly
  higher than during the second, so why only the first one failed is not known. Neither is the rate that a quiet machine
  sustains.
- Each run is short: 2 minutes after the warm-up, on an empty database.
- In some runs the service logged that `http.server.request.duration` recorded a negative value, which the
  histogram rejects. http4k's filter times a request with the wall clock (`Clock.systemUTC()`), so a clock that steps
  back gives a negative duration; that the clock of the Docker Desktop virtual machine did so is *inferred*. The
  percentiles above come from k6, not from that metric.
