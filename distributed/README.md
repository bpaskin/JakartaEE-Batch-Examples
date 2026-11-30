# Distributed batch on two Liberty instances

This example runs one `numberChunkJob` execution across two Open Liberty JVMs on the
same machine. Both instances deploy the project's WAR. Liberty's batch dispatcher
sends the square partitions over Jakarta Messaging, and the two instances use the
same Derby network database for job state and checkpoints.
[IBM multi-server partition configuration](https://www.ibm.com/docs/en/was-liberty/nd?topic=djbail-enabling-multiple-server-partitions-support-by-using-liberty-embedded-messaging-provider)

| Process | Local port | Role |
| --- | --- | --- |
| `batchCoordinator` | HTTP 9181, JMS 7280 | Starts and coordinates the job. Runs the cube flow and square partition 0. Hosts the embedded Liberty messaging server. |
| `batchWorker` | HTTP 9182 | Executes square partition 1. |
| Derby Network Server | TCP 1527 | Stores the shared batch repository. |

```mermaid
flowchart TD
    client["Start request"] --> coordinator
    subgraph coordinator["Liberty batchCoordinator"]
        job["Job coordinator and cube flow"] --> queue["Embedded JMS queue"]
        queue -->|Partition 0| local["Square partition executor"]
    end
    queue -->|Partition 1| worker["Liberty batchWorker<br/>Square partition executor"]
    coordinator --> repository[("Shared Derby repository")]
    worker --> repository
```

The [job XML](../src/main/resources/META-INF/batch-jobs/numberChunkJob.xml) defines
the two square partitions and their input ranges. The
[shared Liberty configuration](liberty/shared/config/batch-common.xml) defines
the database, queue, and JMS message selector. Each server supplies a value for
`batch.partition.number`, so its executor receives the corresponding partition.

## Build and start

Use JDK 17 or later and Maven. Run each command from the project root. Use one
terminal for each of the three processes and a separate terminal for the REST calls.

```sh
mvn -Pdistributed verify
```

The profile creates the two Liberty servers and stages their shared configuration,
the application WAR, and the Derby JARs under `target/distributed/usr`. Liberty is
installed under `target/liberty/wlp`.

In the first terminal, start the shared Derby database and wait for it to accept connections.

```sh
mkdir -p target/distributed/database
java -Dderby.system.home="$PWD/target/distributed/database" \
  -cp 'target/distributed/usr/shared/resources/derby/*' \
  org.apache.derby.drda.NetworkServerControl start -h 127.0.0.1 -p 1527
```

In the second terminal, start the coordinator and wait for Liberty to report that it is ready.

```sh
WLP_USER_DIR="$PWD/target/distributed/usr" target/liberty/wlp/bin/server run batchCoordinator
```

In the third terminal, start the worker. Wait for `CWSIV0556I`, which confirms that
the worker's JMS executor can receive work.

```sh
WLP_USER_DIR="$PWD/target/distributed/usr" target/liberty/wlp/bin/server run batchWorker
```

## Start and inspect a job

Send the start request to the coordinator.

```sh
API=http://127.0.0.1:9181/jakartaBatchExample/api
curl -i -X POST "$API/jobs/chunk/start?count=12"
```

The response contains an execution ID and a `Location` header. Fetch that URL until
`finished` is `true` and `batchStatus` is `COMPLETED`. The status includes both
`squareNumbers` and `cubeNumbers`. Each step should report 12 items read and written.
The same execution ID is visible at `GET /api/jobs/{executionId}` on port 9182 because
both instances use the shared repository.

Check both server logs to see where the work ran.

```sh
grep -H -E 'squareNumbers wrote|cubeNumbers wrote' \
  target/distributed/usr/servers/batchCoordinator/logs/messages.log \
  target/distributed/usr/servers/batchWorker/logs/messages.log
```

For `count=12`, the coordinator logs the squares of 1–6 and cubes of 1–12. The worker
logs the squares of 7–12, including the chunks `[49, 64, 81, 100]` and `[121, 144]`.

To try stopping an execution, start a new run with `count=100` and send
`POST /jobs/chunk/{executionId}/stop` to the coordinator using the returned ID.
Poll the status URL until the execution reaches `STOPPED`.

## Shut down

Use Ctrl+C in the worker, coordinator, and Derby terminals, in that order. The
Derby database and Liberty logs are under `target/distributed`.
