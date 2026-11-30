# Jakarta Batch Example

A Jakarta EE 10 WAR with two Jakarta Batch 2.1 jobs for Open Liberty or WebSphere Liberty.
Both jobs have REST endpoints to start an execution, request a stop, and read its status.

| Job | Processing model | Result |
| --- | --- | --- |
| `greetingJob` | Three sequential batchlets | Logs the preparation and greetings, then records a summary as the job exit status. |
| `numberChunkJob` | Two parallel chunk flows, with a partitioned square step | Squares and cubes the same input sequence in separate flows and logs their output. |

[Batch concepts](#batch-concepts) · [Run locally](#run-locally) · [Job flows](#job-flows) ·
[REST API](#rest-api) · [Build the WAR](#build-the-war) · [Deploy to Liberty](#deploy-to-an-existing-liberty-server)

## Batch concepts

![Jakarta Batch infographic comparing batchlets, chunk steps, splits, partitions, and distributed batch with two Liberty partition executors](docs/images/how-jakarta-batch-works.png)

## Run locally

Use JDK 17 or later and Maven 3.8 or later. Run from the project root.

```sh
mvn liberty:run
```

The Maven plugin installs Open Liberty, builds the WAR, and deploys it to
the `jakartaBatchExample` server. The local API base is
`http://localhost:9081/jakartaBatchExample/api`.

Press Ctrl+C to stop the foreground server. Use `mvn liberty:dev` for development with
automatic reload. For a server started with `mvn liberty:start`, use `mvn liberty:stop`.

The sample binds to `localhost` on port `9081` and serves HTTP without authentication.
The port and application context root are defined in
[`server.xml`](src/main/liberty/config/server.xml). The batch repository is in memory
for this configuration, so a server restart clears execution history.

## Job flows

### Greeting job

[`greetingJob.xml`](src/main/resources/META-INF/batch-jobs/greetingJob.xml) passes the
`name` and `count` job parameters to each batchlet. The JSL `next` attributes connect
the steps in order. Each step runs a CDI bean named by its `batchlet ref` attribute.

```mermaid
flowchart TD
    start([Start greetingJob]) --> prepare["prepareGreeting<br/>Log the recipient and planned count"]
    prepare --> greet["greet<br/>Log one greeting per iteration"]
    greet -->|Finish all greetings| summary["summarizeGreeting<br/>Log the result and set the job exit status"]
    summary --> completed([COMPLETED])
    stop["REST stop request"] -.-> greet
    greet -->|Observe the stop flag| stopped([STOPPED])
```

| Step ID | Batchlet | What it does |
| --- | --- | --- |
| `prepareGreeting` | [`PrepareGreetingBatchlet`](src/main/java/com/example/batch/PrepareGreetingBatchlet.java) | Logs the execution ID, the recipient, and the planned greeting count. |
| `greet` | [`GreetingBatchlet`](src/main/java/com/example/batch/GreetingBatchlet.java) | Logs each greeting and waits 250 ms between iterations so a running job can be observed. |
| `summarizeGreeting` | [`SummarizeGreetingBatchlet`](src/main/java/com/example/batch/SummarizeGreetingBatchlet.java) | Logs the summary and sets it on `JobContext`. A run with `name=Brian&count=3` ends with `Greeted Brian 3 time(s).` |

When a stop arrives during `greet`, Liberty calls the batchlet's `stop()` method. The
method sets a `volatile` flag that the processing loop checks between greetings.
Once the step stops, the job ends as `STOPPED` and skips `summarizeGreeting`.

### Chunk job

[`numberChunkJob.xml`](src/main/resources/META-INF/batch-jobs/numberChunkJob.xml)
defines a split named `parallelPowers`. Liberty runs `squareFlow` and `cubeFlow`
concurrently and waits for both to finish. Each flow independently reads the integers
from 1 through `count`. [Jakarta Batch 2.1 specification](https://jakarta.ee/specifications/batch/2.1/jakarta-batch-spec-2.1.html#split)

```mermaid
flowchart TD
    start([Start numberChunkJob]) --> split["parallelPowers split"]
    stop["REST stop request"] -.-> split
    split --> square["squareFlow<br/>squareNumbers"]
    split --> cube["cubeFlow<br/>cubeNumbers<br/>Cube each item and log chunks"]
    square --> first["Partition 0<br/>Square the first 50%"]
    square --> second["Partition 1<br/>Square the remaining inputs"]
    first --> squaresDone["Wait for square partitions"]
    second --> squaresDone
    squaresDone --> join["Wait for both flows"]
    cube --> join
    join -->|Both flows finish successfully| completed([COMPLETED])
    join -->|Stop finishes| stopped([STOPPED])
```

| Chunk component | Role |
| --- | --- |
| [`NumberItemReader`](src/main/java/com/example/batch/NumberItemReader.java) | Reads its assigned range, waits 125 ms per item, and returns the last read position as its checkpoint. Each square partition has its own reader. The cube step reads the full range in one reader. |
| [`NumberPowerProcessor`](src/main/java/com/example/batch/NumberPowerProcessor.java) | Raises each integer to the exponent configured in the job XML. The square step uses 2 and the cube step uses 3. |
| [`NumberItemWriter`](src/main/java/com/example/batch/NumberItemWriter.java) | Logs the batch execution ID, step name, and the list of transformed values. |

The `squareNumbers` step declares `<plan partitions="2" threads="2">` in the job XML.
The plan assigns the percentage boundaries 0–50 and 50–100. The reader applies each
boundary to `count` and rounds down. It reads items above the lower boundary through
the upper boundary, so the two ranges cover the input exactly once. With `count=1`,
partition 0 has no work and partition 1 processes the single item.

Both steps use `item-count="4"`. Each square partition writes and checkpoints its own
chunks, including a final partial chunk when needed. For `count=5`, partition 0 reads
1–2 and writes `[1, 4]`. Partition 1 reads 3–5 and writes `[9, 16, 25]`. In parallel,
`cubeNumbers` writes `[1, 8, 27, 64]` and `[125]`. Log messages from the partitions and
the cube flow can interleave.

A stop request targets the entire execution. Liberty brings the active chunk steps
to a stop and may write a partial chunk before the job reaches `STOPPED`.
The reader supports reopening from a checkpoint through the Batch runtime. Use the
original `count` and partition boundaries when restarting through Liberty so the
square partition ranges match their checkpoints. The sample REST API exposes start, stop, and status operations.

## REST API

Paths are relative to `http://localhost:9081/jakartaBatchExample/api`. Requests carry
parameters in the query string and require no request body.

| Method | Path | Purpose |
| --- | --- | --- |
| POST | `/jobs/greeting/start` | Start `greetingJob`. |
| POST | `/jobs/greeting/{executionId}/stop` | Request a stop for a greeting execution. |
| POST | `/jobs/chunk/start` | Start `numberChunkJob`. |
| POST | `/jobs/chunk/{executionId}/stop` | Request a stop for a chunk execution. |
| GET | `/jobs/{executionId}` | Read the job and step status for either job. |
| POST | `/jobs` | Start `greetingJob` using the original endpoint. |

### Start parameters

| Job | Parameter | Default | Validation and meaning |
| --- | --- | --- | --- |
| Greeting | `name` | `World` | Recipient. After trimming, the name must contain 1–80 characters and no control characters. URL-encode names that contain spaces or reserved URL characters. |
| Greeting | `count` | `5` | Integer from 1 to 100. Number of greetings to log. |
| Chunk | `count` | `12` | Integer from 1 to 100. Number of inputs processed by each flow. |

### Responses and status

Each accepted start creates a new execution with its own ID. Start and stop respond with
HTTP `202 Accepted` and a `Location` header pointing to the status endpoint. The JSON
body carries the same URL. The following example is an accepted greeting start.

```json
{
  "executionId": 1,
  "jobName": "greetingJob",
  "statusUrl": "http://localhost:9081/jakartaBatchExample/api/jobs/1"
}
```

The stop response uses the same format and identifies the existing execution. If the
execution is already `STOPPING`, another stop request can also return HTTP 202.
Fetch the status URL until `finished` is `true` to confirm the outcome.

| HTTP status | Meaning |
| --- | --- |
| `200 OK` | The status endpoint found the execution. |
| `202 Accepted` | The start or stop request was accepted. |
| `400 Bad Request` | A start parameter failed validation. |
| `404 Not Found` | The execution ID was unknown, or the stop endpoint belonged to the other job. |
| `409 Conflict` | The execution was no longer running when a stop was requested. |

Application errors return a JSON object with an `error` message. Successful start,
stop, and status responses include `Cache-Control: no-store`.

| Status field | Meaning |
| --- | --- |
| `executionId`, `jobName` | The execution ID and the Jakarta Batch job name. |
| `batchStatus` | Runtime state, such as `STARTING`, `STARTED`, `STOPPING`, or `COMPLETED`. |
| `finished` | True for `COMPLETED`, `STOPPED`, `FAILED`, and `ABANDONED`. |
| `exitStatus` | The job outcome string. The greeting summary supplies its own message. |
| `createTime`, `startTime`, `endTime` | ISO 8601 UTC timestamps as they become available. |
| `parameters` | The job parameters as strings, including values supplied by defaults. |
| `steps` | Recorded step executions, each with `stepName`, `batchStatus`, `exitStatus`, `startTime`, `endTime`, and a `metrics` object. |

During startup, `steps` can be empty while Liberty initializes the step executions.
The chunk step metrics include `READ_COUNT`, `WRITE_COUNT`, and `COMMIT_COUNT`.
The `squareNumbers` step reports totals across its partitions. Use `stepName` and
the step timestamps to compare the two flows.

### Try both jobs

Run these from a second terminal while Liberty is running. Copy a `statusUrl` from
either response and fetch it with `curl`.

```sh
API=http://localhost:9081/jakartaBatchExample/api

curl -i -X POST "$API/jobs/greeting/start?name=Brian&count=3"
curl -i -X POST "$API/jobs/chunk/start?count=5"

# Use the execution ID returned by the start request.
curl -fsS "$API/jobs/1"
```

To try stopping both jobs, start longer executions. This example uses Python 3 to
extract each execution ID from its start response, then gives the job a second to run.

```sh
for job in greeting chunk; do
    execution_id=$(curl -fsS -X POST "$API/jobs/$job/start?count=100" |
        python3 -c 'import json, sys; print(json.load(sys.stdin)["executionId"])')
    sleep 1
    curl -i -X POST "$API/jobs/$job/$execution_id/stop"
    curl -fsS "$API/jobs/$execution_id"
    printf '\n'
done
```

Use each stop response's status URL to confirm `STOPPED`. Watch the greeting messages
and the chunk writers' output in Liberty's `messages.log`.

```sh
tail -f target/liberty/wlp/usr/servers/jakartaBatchExample/logs/messages.log
```

## Build the WAR

Build the deployable archive with `mvn clean package`. The WAR is
`target/jakartaBatchExample.war`.

## Deploy to an existing Liberty server

1. Enable the features from the sample [`server.xml`](src/main/liberty/config/server.xml).
2. Build with `mvn clean package` and copy `target/jakartaBatchExample.war` into the server's
   `dropins/` directory. For deployments managed in `server.xml`, install the WAR in
   `apps/` and use the sample's `webApplication` element.
3. Use the target server's host, port, and context root when calling the API.

| Feature | Role |
| --- | --- |
| `batch-2.1` | Runs and tracks Jakarta Batch job executions. |
| `restfulWS-3.1` | Exposes the REST endpoints. |
| `cdi-4.0` | Discovers named batch artifacts and injects the job operator and contexts. |
| `jsonb-3.0` | Serializes the REST response bodies as JSON. |

The WAR uses Liberty-provided Jakarta APIs. The sample's Maven configuration and
server features are defined in [`pom.xml`](pom.xml) and
[`server.xml`](src/main/liberty/config/server.xml).
[Open Liberty Jakarta EE platform features](https://www.openliberty.io/docs/latest/reference/platform/JakartaEE.html)

### View jobs in Admin Center or LibertyConsole

Deploy the WAR to the Liberty server that will run the jobs. Enable `batch-2.1` and
`batchManagement-1.0` there and configure HTTPS for the console. Start the jobs
through that server's sample REST API so their executions appear in its batch
repository. [Open Liberty Batch Management feature](https://www.openliberty.io/docs/latest/reference/feature/batchManagement-1.0.html)

- **Liberty Admin Center.** Enable `adminCenter-1.0`, sign in at `/adminCenter` over
  HTTPS, and open **Java Batch** from the Toolbox. The account needs a reader or
  administrator management role and a `com.ibm.ws.batch` authorization role
  such as `batchAdmin`. [Open Liberty Admin Center setup](https://www.openliberty.io/docs/latest/admin-center.html)
- **LibertyConsole.** Install and enable `usr:console-1.0`, open `/console/` over
  HTTPS, and sign in as an administrator with access to the Batch Management API.
  Open the **Batch** page to view job instances, executions, and steps.
  [LibertyConsole on GitHub](https://github.com/bpaskin/LibertyConsole)

## Source layout

| File or directory | Role |
| --- | --- |
| [`RestApplication.java`](src/main/java/com/example/batch/RestApplication.java) | Mounts the REST application at `/api`. |
| [`JobResource.java`](src/main/java/com/example/batch/JobResource.java) | Validates requests, checks the job associated with a stop request, and calls the injected Jakarta Batch `JobOperator`. |
| [`META-INF/batch-jobs/`](src/main/resources/META-INF/batch-jobs) | Holds both Job Specification Language (JSL) files. Maven packages them under `WEB-INF/classes/META-INF/batch-jobs/` in the WAR. |
| [`beans.xml`](src/main/webapp/WEB-INF/beans.xml) | Enables annotated CDI bean discovery for the application. |
