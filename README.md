# Job Queue Service

## 1. Project Overview

This repository implements a **priority-based asynchronous job queue** with REST submission, scheduled/cron materialization, configurable retries, per-priority dead-letter queues (DLQs), and an operator UI.

**Problem it solves:** HTTP clients need to submit work that should not block the request thread—especially work that may fail transiently, must run later (scheduled/cron), or must be observed through a full lifecycle (queued → running → success/failure/DLQ). The system accepts jobs quickly, persists lifecycle state, and executes work on a pool of in-process workers under strict priority ordering.

**Primary audience:**
- **Backend / platform developers** learning or prototyping job-queue semantics
- **Operators** using the React admin UI to submit jobs, inspect queues/DLQs, and read execution logs
- **Interview / demo environments** where an in-memory stack (H2 + in-JVM queues) is acceptable

> **Scope note:** Persistence and ready queues are **in-memory** (H2 `mem:` + `DelayQueue`). Data does not survive process restart. Multi-node horizontal scaling of workers against a shared queue is **not** implemented.

---

## 2. High-Level Architecture

### Pattern

The system is a **modular monolith** packaged as two deployable units:

| Unit | Role |
|------|------|
| **Backend** | Spring Boot REST API + JPA + scheduled `Dispatcher` + in-process workers |
| **Frontend** | React (Vite) SPA served by Nginx; proxies `/api` to the backend |

Architectural style blends:
- **Layered / MVC-style API** (`api` → `service` → `job` repositories)
- **Producer–consumer / event-loop dispatch** (`Dispatcher` tick drives the queue)
- **Factory-based extensibility** (`QueueFactory`, `WorkerFactory`) for lanes and workers

There are **no external message brokers** (no Redis/Kafka/SQS) and **no microservice mesh**—queues live inside the backend JVM.

### Separation of concerns

| Module | Responsibility |
|--------|----------------|
| `api` | HTTP controllers and DTOs |
| `service` | Submit/validation, cron helpers, logging, orchestration used by APIs |
| `job` | Domain entities (`JobDefinition`, `JobRun`, `JobLog`) and JPA repositories |
| `queue` | In-memory priority lanes (ready queue + DLQ) via `QueueFactory` / `QueueManager` |
| `worker` | `Worker` interface, `SimulatedWorker` execution, `WorkerFactory` |
| `dispatch` | Scheduled tick: materialize, promote retries, reconcile, DLQ SLA, claim, execute |
| `config` | CORS, `AppProperties`, `TransactionTemplate` |

### Mermaid — system architecture

```mermaid
flowchart TB
  subgraph clients [Clients]
    Browser[React_Admin_UI]
    Curl[HTTP_Clients]
  end

  subgraph frontendSvc [Frontend_Container]
    Nginx[Nginx_Static_and_API_Proxy]
  end

  subgraph backendSvc [Backend_Container]
    API[Spring_REST_Controllers]
    JobService[JobService]
    Dispatcher[Dispatcher_Scheduled_Tick]
    QueueMgr[QueueManager]
    WorkerFactory[WorkerFactory]
    Workers[SimulatedWorkers_w1_w2_w3]
    subgraph memory [In_Process_State]
      H2[(H2_InMemory_DB)]
      P1[P1_Ready_and_DLQ]
      P2[P2_Ready_and_DLQ]
      P3[P3_Ready_and_DLQ]
    end
  end

  Browser --> Nginx
  Curl --> Nginx
  Curl --> API
  Nginx -->|proxy_/api| API
  API --> JobService
  JobService --> H2
  JobService --> QueueMgr
  QueueMgr --> P1
  QueueMgr --> P2
  QueueMgr --> P3
  Dispatcher --> JobService
  Dispatcher --> QueueMgr
  Dispatcher --> WorkerFactory
  Dispatcher --> H2
  WorkerFactory --> Workers
  Dispatcher -->|claim_and_execute| Workers
```

---

## 3. Core Workflows & Data Flow

### Domain split: definition vs run

- **`JobDefinition`**: Stable subscription / policy (schedule type, cron window, `maxRuns`, retry/timeout policy, optional worker affinity). Submit returns this id as `jobId` / `definitionId`.
- **`JobRun`**: One concrete execution (or retry chain) created when a fire is due. Queue items, claims, and per-attempt logs attach to runs.
- **`JobLog`**: Append-only execution trail; stores both `runId` and `definitionId` for aggregation.

### Critical journey A — Submit ONCE and execute

1. Client `POST /api/v1/jobs` with `scheduleType=ONCE`.
2. `JobService` persists definition + immediate `JobRun` (`QUEUED`), enqueues into the priority ready lane.
3. `Dispatcher.tickDispatch` selects an idle worker (P1→P2→P3), claims the run in DB (`RUNNING` + lease), executes `SimulatedWorker`.
4. Success → `SUCCEEDED`; failure → retry with exponential backoff + jitter, or `FAILED` when retries are exhausted.

### Critical journey B — CRON materialization

1. Client submits `CRON` with required `scheduleEndAt` and `maxRuns` (estimated fires must not exceed `maxRuns`).
2. Definition stays `ACTIVE` with `nextFireAt`.
3. Each dispatcher tick, `tickMaterialize` creates runs when due, advances `nextFireAt`, and completes the definition at end/`maxRuns`.

### Mermaid — sequence (ONCE submit → execute)

```mermaid
sequenceDiagram
  participant Client
  participant API as JobController
  participant Svc as JobService
  participant DB as H2_JobRun
  participant QM as QueueManager
  participant Disp as Dispatcher
  participant W as SimulatedWorker

  Client->>API: POST_/api/v1/jobs_ONCE
  API->>Svc: submit(request)
  Svc->>DB: save_Definition_and_Run_QUEUED
  Svc->>QM: enqueueReady(run)
  Svc-->>Client: 202_definitionId_runId

  loop every_dispatch_interval_ms
    Disp->>QM: peekReadyBatch_P1_then_P2_P3
    Disp->>DB: claimRun_version_and_lease
    alt claim_won
      Disp->>W: execute(run)
      W-->>Disp: JobResult
      Disp->>DB: SUCCEEDED_or_RETRYING_or_FAILED
    else claim_lost
      Disp->>Disp: skip
    end
  end

  Client->>API: GET_/api/v1/jobs/{runId}
  API-->>Client: status_retries_timestamps
```

---

## 4. Technical Stack & Dependencies

### Backend

| Technology | Version / notes |
|------------|-----------------|
| Java | 21 |
| Spring Boot | 3.3.5 |
| Spring Web | REST API |
| Spring Data JPA / Hibernate | ORM |
| Spring Scheduling | `@EnableScheduling` for `Dispatcher` |
| H2 | In-memory JDBC (`jdbc:h2:mem:jobqueue`) |
| Maven | Build (`pom.xml`) |

### Frontend

| Technology | Version / notes |
|------------|-----------------|
| React | 18.x |
| Vite | 5.x |
| Nginx | Serves SPA; reverse-proxies `/api` → `backend:8080` |

### Infrastructure (as defined in-repo)

| Dependency | Role |
|------------|------|
| Docker / docker-compose | Build and run `backend` + `frontend` |
| In-JVM `DelayQueue` / concurrent collections | Ready queues and DLQs |
| H2 console | Optional at `/h2-console` on the backend port |

**Not present in this codebase:** PostgreSQL, Redis, Kafka, authentication/authorization services, object storage, or external worker fleets.

---

## 5. Repository Structure

```text
sample_proj/
├── backend/                          # Spring Boot job-queue service
│   ├── Dockerfile                    # Multi-stage Maven build → JRE image
│   ├── pom.xml                       # Dependencies and Java 21 toolchain
│   └── src/
│       ├── main/java/com/sample/jobqueue/
│       │   ├── api/                  # REST controllers + request/response DTOs
│       │   ├── config/               # AppProperties, CORS, TransactionTemplate
│       │   ├── dispatch/             # Dispatcher tick pipeline
│       │   ├── job/                  # Entities, enums, JPA repositories
│       │   ├── queue/                # QueueFactory, PriorityLane, QueueManager
│       │   ├── service/              # JobService, CronSupport, RetryBackoff, logs
│       │   ├── worker/               # Worker SPI, SimulatedWorker, WorkerFactory
│       │   └── JobQueueApplication.java
│       ├── main/resources/
│       │   └── application.yml       # Server, H2, app.* tuning
│       └── test/                     # Unit + Spring Boot integration tests
├── frontend/                         # React operator UI
│   ├── Dockerfile                    # Vite build → Nginx image
│   ├── nginx.conf                    # Static files + /api proxy
│   └── src/
│       ├── api/                      # fetch client for REST
│       └── components/               # Submit, definition/runs/logs, queue admin
├── scripts/
│   └── test-cases-ubuntu.sh          # Happy/failure curl scenarios (Linux date)
└── docker-compose.yml                # backend :8080, frontend :80
```

### REST surface (backend)

| Method | Path | Purpose |
|--------|------|---------|
| `POST` | `/api/v1/jobs` | Submit job (`ONCE` / `SCHEDULED` / `CRON`) |
| `GET` | `/api/v1/jobs/{runId}` | Run status |
| `GET` | `/api/v1/jobs/{runId}/logs` | Logs for one run |
| `GET` | `/api/v1/definitions/{id}` | Definition / cron subscription status |
| `GET` | `/api/v1/definitions/{id}/runs` | All runs under a definition |
| `GET` | `/api/v1/definitions/{id}/logs` | Aggregated logs |
| `GET` | `/api/v1/queues` | Ready + DLQ depths and job ids; worker idle flags |
| `DELETE` | `/api/v1/queues/{queueName}/jobs` | Admin remove by job ids |
| `GET` | `/api/v1/workers` | Worker list |
| `GET` | `/api/v1/dispatcher` | Dispatcher enabled flag, `lastTickAt`, `tickCount` |

### Mermaid — `JobRun` lifecycle

```mermaid
stateDiagram-v2
  [*] --> QUEUED: materialize_or_submit_ONCE
  QUEUED --> RUNNING: dispatcher_claim
  RUNNING --> SUCCEEDED: worker_success
  RUNNING --> RETRYING: transient_failure_with_retries_left
  RUNNING --> FAILED: retries_exhausted_or_maxRetries_0
  RETRYING --> QUEUED: backoff_elapsed_promote
  QUEUED --> DLQ: queueWaitTimeout_exceeded
  QUEUED --> CANCELLED: admin_remove_from_queue
  DLQ --> CANCELLED: admin_remove_from_DLQ
  SUCCEEDED --> [*]
  FAILED --> [*]
  CANCELLED --> [*]
  DLQ --> [*]
```

### Mermaid — core domain relationships

```mermaid
classDiagram
  class JobDefinition {
    UUID id
    Priority priority
    ScheduleType scheduleType
    String cronExpression
    Instant scheduleEndAt
    int maxRuns
    int runCount
    Instant nextFireAt
    String workerId
    DefinitionStatus status
  }
  class JobRun {
    UUID id
    UUID definitionId
    int fireIndex
    Priority priority
    RunStatus status
    String lockedBy
    Instant leaseUntil
    Instant nextRunnableAt
    int retryCount
    int maxRetries
  }
  class JobLog {
    Long id
    UUID runId
    UUID definitionId
    String level
    String message
  }
  class PriorityLane {
    Priority priority
    DelayQueue ready
    Queue dlq
  }
  class Worker {
    <<interface>>
    execute(JobRun) JobResult
  }
  JobDefinition "1" --> "*" JobRun : materializes
  JobRun "1" --> "*" JobLog : emits
  PriorityLane --> JobRun : tracks_runIds
  Worker --> JobRun : executes
```

### Worker & queue model (as implemented)

- **Queues:** `P1`, `P2`, `P3`, each with `P*_DLQ`.
- **Workers:** Shared pool (`APP_WORKERS`, default `w1,w2,w3`). Idle workers pull **highest priority first** (P1→P2→P3).
- **Affinity:** Optional `workerId` on submit restricts which worker may claim the run.
- **Work payload (v1):** JSON consumed by `SimulatedWorker` (`durationMs`, `failUntilAttempt`, `forceFail`, `message`)—no external job executors are wired.

### Retry & DLQ rules (as implemented)

| Condition | Outcome |
|-----------|---------|
| Transient failure / timeout | Retry with delay `2^retryCount + jitter` seconds; else `FAILED` |
| Wait in ready queue &gt; `queueWaitTimeoutMs` | Move to priority DLQ; error `no time to process` |
| CRON fires estimated in window &gt; `maxRuns` | Submit rejected (`400`) |

---

## 6. Setup & Local Development

### Prerequisites

- Docker Engine and **docker-compose** (v1 hyphenated CLI is used in docs/scripts)
- For native backend tests: JDK 21 + Maven 3.9+
- For native frontend: Node.js 20+ (optional; Docker builds the UI)

No `.env.example` file exists in the repository. Configuration is via `application.yml` and `docker-compose.yml` environment variables.

### Environment variables (backend)

| Variable | Purpose | Default / example |
|----------|---------|-------------------|
| `APP_WORKERS` | Comma-separated worker ids created at startup | `w1,w2,w3` |
| `APP_CORS_ORIGINS` | Allowed browser origins | localhost + deploy host |
| `APP_DISPATCHER_ENABLED` | Enable scheduled dispatcher | `true` |
| `JAVA_TOOL_OPTIONS` | JVM heap / GC for small hosts | set in compose |

Application-level tuning in `application.yml` (not all exposed as env): `app.dispatch-interval-ms`, `app.materialize-batch-size`, `app.ready-peek-size`, `app.default-max-runs`, `app.absolute-max-runs`.

### Run with Docker (recommended)

From the repository root:

```bash
docker-compose up --build -d
```

On memory-constrained hosts (e.g. 512MB), add swap and build services separately to avoid Maven exit code **137** (OOM kill):

```bash
sudo fallocate -l 2G /swapfile && sudo chmod 600 /swapfile
sudo mkswap /swapfile && sudo swapon /swapfile

docker-compose build backend
docker-compose build frontend
docker-compose up -d
```

**Endpoints after start:**

| URL | Description |
|-----|-------------|
| `http://<host>/` | React UI (frontend port **80**) |
| `http://<host>/api/v1/...` | API via Nginx proxy |
| `http://<host>:8080/api/v1/...` | API direct to backend |
| `http://<host>:8080/h2-console` | H2 console (JDBC `jdbc:h2:mem:jobqueue`, user `sa`, empty password) |

Current compose advertises public host `139.59.36.12` in CORS and Nginx `server_name`; adjust those values when deploying elsewhere.

### Verify dispatcher and workers

```bash
curl -s http://127.0.0.1/api/v1/workers
curl -s http://127.0.0.1/api/v1/dispatcher
# expect enabled=true and tickCount increasing over a few seconds
```

### Ubuntu API smoke / scenario script

```bash
chmod +x scripts/test-cases-ubuntu.sh
BASE=http://127.0.0.1 ./scripts/test-cases-ubuntu.sh          # all cases
BASE=http://127.0.0.1 ./scripts/test-cases-ubuntu.sh H1 F4    # subset
```

### Backend tests (local JDK)

```bash
cd backend
mvn test
```

Integration tests activate the `test` profile (`application-test.yml`), which sets `app.dispatcher.enabled=false` so the scheduler does not compete with deterministic API/service tests.

### Frontend local dev (optional)

With backend already on `:8080`:

```bash
cd frontend
npm install
npm run dev
```

Vite dev server proxies `/api` to `http://localhost:8080` (see `vite.config.js`).

### Scaling workers without code changes

Increase the in-process worker pool via environment and recreate the backend container:

```bash
# in docker-compose.yml
APP_WORKERS: w1,w2,w3,w4,w5,w6
docker-compose up -d --force-recreate backend
```

Runtime add/remove worker HTTP APIs are **not** implemented. Multi-instance scale-out against a shared queue requires an external broker and shared database—neither is in this repository.

---

## License

Not specified in the repository.
