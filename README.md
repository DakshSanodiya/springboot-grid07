# Grid07 – Core API & Guardrails

Spring Boot microservice implementing a high-performance API gateway with Redis-backed concurrency guardrails, a real-time virality engine, and a smart notification batching system.

---

## Tech Stack

| Layer | Technology |
|-------|-----------|
| Runtime | Java 17, Spring Boot 3.2 |
| Database | PostgreSQL 16 (JPA/Hibernate) |
| Cache / State | Redis 7 (Spring Data Redis + Lettuce) |
| Containerisation | Docker / Docker Compose |

---

## Quick Start

### 1. Start infrastructure

```bash
docker compose up -d
```

This spins up PostgreSQL on port `5432` and Redis on port `6379`.

### 2. Run the application

```bash
./mvnw spring-boot:run
```

The API is available at `http://localhost:8080`.

### 3. Import the Postman collection

Import `Grid07_API.postman_collection.json` into Postman. Set the collection variable `baseUrl` to `http://localhost:8080`.

---

## API Endpoints

| Method | Path | Description |
|--------|------|-------------|
| `POST` | `/api/users` | Create a user |
| `POST` | `/api/bots` | Create a bot |
| `POST` | `/api/posts` | Create a post |
| `GET`  | `/api/posts/{id}` | Get post + virality score |
| `POST` | `/api/posts/{id}/comments` | Add a comment (human or bot) |
| `POST` | `/api/posts/{id}/like` | Like a post |

### Bot Comment Request (requires guardrail fields)

```json
{
  "authorId": 1,
  "authorType": "BOT",
  "content": "Great post!",
  "depthLevel": 0,
  "humanOwnerId": 5
}
```

`humanOwnerId` is the ID of the human whose post is being replied to — used for the cooldown check.

---

## Architecture

```
HTTP Request
     │
     ▼
PostController
     │
     ▼
PostService
  ├── GuardrailService   ← Redis checks FIRST (Phase A)
  ├── CommentRepository  ← Postgres write (Phase B)
  └── ViralityService    ← Redis score update (Phase C)
  └── NotificationService← Redis notify queue (Phase C)
```

**Statelessness guarantee**: No `HashMap`, no `static` variables, no instance state. All counters and flags live exclusively in Redis.

---

## How Thread Safety is Guaranteed (Phase 2 Atomic Locks)

This is the core of the assignment. Here is the exact approach for each guardrail:

### 1. Horizontal Cap – max 100 bot replies per post

**Redis key:** `post:{id}:bot_count`

**Strategy: INCR-then-check**

```
newCount = INCR post:{id}:bot_count
if newCount > 100:
    DECR post:{id}:bot_count   ← roll back
    reject with 429
```

Redis `INCR` is a single atomic operation executed in Redis's single-threaded command loop. There is **no window between a read and a write** — the increment and the return of the new value are indivisible. This means 200 concurrent threads each get a unique, monotonically increasing integer back. Exactly the first 100 threads get values 1–100 and proceed. Threads 101–200 see values > 100 and are rejected. The subsequent `DECR` on failure keeps the counter accurate for future auditing.

**Why not `GET` then `SET`?**  A `GET`/compare/`SET` sequence has a TOCTOU (time-of-check/time-of-use) race window. Two threads could both read `99`, both decide to proceed, and both write `100`, letting 101 bots through. `INCR` has no such window.

### 2. Vertical Cap – max 20 depth levels

**No Redis needed.** The `depthLevel` field is an integer in the request body. If `depthLevel > 20` we reject immediately before touching Redis or Postgres. No concurrency issue exists here — it is a pure validation.

### 3. Cooldown Cap – one interaction per bot-human pair per 10 minutes

**Redis key:** `cooldown:bot_{id}:human_{id}` with `TTL = 600 seconds`

**Strategy: SET NX EX (set-if-not-exists with expiry)**

```
result = SET cooldown:bot_1:human_5  "1"  NX  EX  600
if result == nil:   ← key already existed
    reject with 429
```

`SET NX` is atomic. Only **one** caller can create a key that doesn't yet exist — all concurrent callers receive `nil` for the already-existing key. The `EX 600` ensures the lock auto-expires after 10 minutes without any additional cleanup job.

In Spring Data Redis this maps to:
```java
Boolean isNew = redis.opsForValue()
    .setIfAbsent(key, "1", Duration.ofSeconds(600));
```

### Rollback on DB failure

If the PostgreSQL write fails after Redis guardrails pass, we explicitly:
1. `DECR post:{id}:bot_count` to release the horizontal slot.
2. `DEL cooldown:bot_{id}:human_{id}` to release the cooldown reservation.

This prevents a failed DB write from permanently consuming a bot's interaction slot.

---

## Phase 3 – Notification Engine

### Redis Throttler

```
SET notif_cooldown:user_{id}  "1"  NX  EX  900
├── returns true  → first notification in 15 min → log immediately
└── returns nil   → already notified → RPUSH user:{id}:pending_notifs "<message>"
```

### CRON Sweeper

Runs every **5 minutes** (`@Scheduled(cron = "0 */5 * * * *")`).

For each `user:*:pending_notifs` key found via `KEYS`:
1. `LRANGE key 0 -1` — fetch all pending messages.
2. Count them.
3. Log: `"Summarized Push Notification: Bot X and [N] others interacted with your posts."`
4. `DEL key` — clear the list.

---

## Running the Concurrency Test

Requires a live Redis instance:

```bash
docker compose up -d redis
./mvnw test -Dtest=HorizontalCapConcurrencyTest
```

Expected output:
```
✅ Successes:  100
🚫 Rejected:   100
📊 Redis count: 100
```

---

## Project Structure

```
src/main/java/com/grid07/api/
├── Grid07Application.java
├── config/
│   ├── AppProperties.java      ← type-safe config binding
│   ├── RedisConfig.java        ← StringRedisTemplate bean
│   └── RedisKeys.java          ← centralised key constants
├── controller/
│   ├── PostController.java
│   └── SeedControllers.java    ← User + Bot CRUD
├── dto/
│   └── Requests.java
├── entity/
│   ├── User.java
│   ├── Bot.java
│   ├── Post.java
│   ├── Comment.java
│   └── PostLike.java
├── exception/
│   ├── GuardrailException.java
│   ├── ResourceNotFoundException.java
│   └── GlobalExceptionHandler.java
├── repository/                 ← JPA repositories
├── scheduler/
│   └── NotificationSweeper.java  ← @Scheduled CRON job
└── service/
    ├── GuardrailService.java   ← Phase 2 atomic locks
    ├── NotificationService.java← Phase 3 throttler
    ├── PostService.java        ← orchestrator
    └── ViralityService.java    ← Phase 1 scores
```
