<div align="center">

# DataFlow Ingestion Engine

**Send a batch. Get a job ID back at once. See what happened to every record.**

An asynchronous CSV and JSON ingestion service built with Spring Boot, with its own operations console.

![Java](https://img.shields.io/badge/Java-25-e76f00?style=flat-square&logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring_Boot-4.1.1-6db33f?style=flat-square&logo=springboot&logoColor=white)
![MySQL](https://img.shields.io/badge/MySQL-8-4479a1?style=flat-square&logo=mysql&logoColor=white)
![Frontend](https://img.shields.io/badge/Frontend-vanilla_JS,_no_build-f0a93b?style=flat-square&logo=javascript&logoColor=white)

<img src="docs/screenshots/dark.png" alt="DataFlow console showing the job pipeline: queued, running, completed and failed" width="900">

</div>

---

## Contents

[The console](#the-console) · [How it works](#how-it-works) · [Run it](#run-it) · [API](#api) · [Design decisions](#design-decisions) · [Limitations](#known-limitations)

## The console

The dashboard is the job lifecycle itself: every job is shown at the stage it is in right now.

| | |
|---|---|
| **Primer** | A guided tour hosted by Leo the lion. It runs when the page loads, can be skipped, and can be replayed. |
| **Four themes** | A rotary dial switches between Dark, Light, Signal (navy, white, red) and Lavender. |
| **Record bars** | Each job shows its valid and rejected records as one split bar. |
| **Audit trail** | Click a job to read every step the backend logged for it. |
| **No build step** | Plain HTML, CSS and JavaScript, served by Spring Boot itself. |

<table>
<tr>
<td width="50%"><img src="docs/screenshots/primer.png" alt="Primer tour explaining how a job travels"><br><sub align="center">Primer</sub></td>
<td width="50%"><img src="docs/screenshots/light.png" alt="Light theme"><br><sub>Light</sub></td>
</tr>
<tr>
<td><img src="docs/screenshots/signal.png" alt="Signal theme"><br><sub>Signal</sub></td>
<td><img src="docs/screenshots/lavender.png" alt="Lavender theme"><br><sub>Lavender</sub></td>
</tr>
</table>

## How it works

```mermaid
flowchart LR
    C[Client or console] -->|POST /api/v1/jobs| R{Rate limiter}
    R -->|over limit| X[429]
    R -->|allowed| S[(Save job: PENDING)]
    S --> A[202 Accepted + jobId]
    S --> Q[[Thread pool queue]]
    Q --> W[Worker thread]
    W --> P[Parser strategy: CSV or JSON]
    P --> V[Validate each record]
    V --> D[(MySQL: counts + audit log)]
```

### Job lifecycle

```mermaid
stateDiagram-v2
    [*] --> PENDING
    PENDING --> RUNNING
    PENDING --> CANCELLED
    RUNNING --> COMPLETED
    RUNNING --> FAILED
    COMPLETED --> [*]
    FAILED --> [*]
    CANCELLED --> [*]
```

A job with some invalid rows still ends as `COMPLETED`; the rejected rows are counted and logged. `FAILED` means the batch could not be processed at all.

## Run it

**You need:** JDK 25, Maven 3.9+, MySQL 8.

```bash
git clone https://github.com/sahastraWin/dataflow-ingestion-engine.git
cd dataflow-ingestion-engine
```

**1. Create the database.** Run [`database/schema.sql`](database/schema.sql) in MySQL Workbench, or:

```bash
mysql -u root -p < database/schema.sql
```

> The script drops and recreates the two tables, so don't run it over data you want to keep.

**2. Set your MySQL password** (never put it in a committed file). In IntelliJ: *Run → Edit Configurations → Environment variables*. In a terminal:

```powershell
$env:DB_PASSWORD = "your_password"
```

```bash
export DB_PASSWORD="your_password"
```

Or set it once in a file Git ignores, `dataflow-engine/config/application.properties`:

```properties
spring.datasource.password=your_password
```

**3. Start the app.**

```bash
cd dataflow-engine
mvn spring-boot:run
```

**4. Open** [http://localhost:8080](http://localhost:8080).

### Configuration

| Variable | Default | Purpose |
|---|---|---|
| `DB_URL` | local `dataflow_db` | JDBC URL |
| `DB_USERNAME` | `root` | Database user |
| `DB_PASSWORD` | empty | Database password |
| `PORT` | `8080` | HTTP port |
| `CORS_ALLOWED_ORIGINS` | `*` | Set this when the frontend is hosted separately |

### Docker

```bash
cd dataflow-engine
docker build -t dataflow-engine .
docker run -p 8080:8080 \
  -e DB_URL="jdbc:mysql://host.docker.internal:3306/dataflow_db?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC" \
  -e DB_PASSWORD="your_password" \
  dataflow-engine
```

## API

| Method | Endpoint | What it does |
|---|---|---|
| `POST` | `/api/v1/jobs` | Submit a batch, returns `202` |
| `GET` | `/api/v1/jobs?status=` | List jobs |
| `GET` | `/api/v1/jobs/{id}` | One job's status and counts |
| `DELETE` | `/api/v1/jobs/{id}` | Cancel a `PENDING` job |
| `GET` | `/api/v1/jobs/{id}/logs?limit=` | Audit trail |
| `GET` | `/api/v1/metrics/job-efficiency` | Success rate and throughput |
| `GET` | `/api/v1/metrics/system-health` | Queue depth and JVM memory |
| `GET` | `/api/v1/metrics/jobs-over-time` | Jobs in a time range |
| `GET` | `/api/v1/metrics/summary` | Efficiency and health together |
| `GET` | `/actuator/health` | Liveness and database check |

<details>
<summary><b>Example request and response</b></summary>

```bash
curl -X POST http://localhost:8080/api/v1/jobs \
  -H "Content-Type: application/json" \
  -d '{"jobName":"sales","dataType":"CSV","priority":1,
       "rawContent":"transaction_id,product_id,customer_id,price,quantity,category\nTXN001,PROD_A,CUST_001,29.99,2,Electronics"}'
```

```json
{
  "jobId": 1,
  "jobName": "sales",
  "status": "PENDING",
  "message": "Job accepted and queued for processing. Use the jobId to track status."
}
```

A Postman collection is in [`dataflow-engine/`](dataflow-engine/DataFlow-Engine-Postman-Collection.json).
</details>

## Design decisions

| Decision | Why |
|---|---|
| **Accept, then process** (`202` + `@Async`) | The request thread is not held while a batch is parsed. |
| **Bounded thread pool** (5 core, 20 max, queue of 500) | When saturated, the caller runs the job itself, which slows new submissions down. |
| **Strategy pattern** for parsers | A new format is a new class; the processing pipeline does not change. |
| **Observer pattern** for job events | Logging and notification react to events without being wired into processing. |
| **Per-client rate limit** (100 per minute) | One client cannot flood the queue. |
| **Scheduled cleanup** | Jobs stuck in `RUNNING` are failed automatically. |

## Project structure

```
├── database/schema.sql          MySQL schema
├── docs/screenshots/            Images used in this README
├── frontend/                    Console, for separate static hosting
└── dataflow-engine/
    ├── src/main/java/…/engine/  controller · service · repository · observer · scheduler
    ├── src/main/resources/static/   Same console, served by Spring Boot
    ├── src/test/                Parser and submission tests (H2, no MySQL needed)
    └── Dockerfile
```

Run the tests with `mvn test`.

## Known limitations

- The rate limiter lives in memory and trusts `X-Forwarded-For`, so it suits a single instance behind a trusted proxy.
- There is no authentication, and CORS allows every origin until `CORS_ALLOWED_ORIGINS` is set.
