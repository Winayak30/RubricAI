# Setup Guide — Running RubricAI Locally

This guide covers every prerequisite, environment variable, and command needed to run **RubricAI** (backend + frontend + databases) after cloning the repository.

---

## 1. Prerequisites

Install these tools on your machine before starting:

| Tool | Required Version | Purpose |
|---|---|---|
| **Java (JDK)** | 21 | Runs the Spring Boot backend (`backend/`). Maven is **not** required globally—the Maven wrapper (`mvnw` / `mvnw.cmd`) is included. |
| **Docker & Docker Compose** | Docker Desktop or Docker Engine | Runs PostgreSQL 16 (`pgvector`) and Redis 7, plus Testcontainers for integration tests. |
| **Node.js & npm** | Node 20+ (LTS) | Installs dependencies, builds, and runs the React + Vite frontend (`frontend/`). |
| **Git** | Any modern version | Cloning and line-ending handling (`backend/mvnw` requires LF on macOS/Linux). |

### Dependency Manifests (No `requirements.txt`)
Because this project uses Java and TypeScript instead of Python, dependencies are managed through:
- **Backend:** [`backend/pom.xml`](backend/pom.xml) (resolved automatically by `./mvnw` / `./mvnw.cmd`)
- **Frontend:** [`frontend/package.json`](frontend/package.json) and [`frontend/package-lock.json`](frontend/package-lock.json) (installed via `npm ci` or `npm install`)

---

## 2. Environment Configuration

Copy the template environment file at the repository root:

**Windows (PowerShell):**
```powershell
Copy-Item .env.example .env
```

**macOS / Linux:**
```bash
cp .env.example .env
```

Edit `.env` and set required values:

| Variable | Required? | Default / Example | Notes |
|---|---|---|---|
| `DB_URL` | Yes | `jdbc:postgresql://localhost:5432/rubricai` | Match `POSTGRES_PORT` if changed. |
| `POSTGRES_PORT` | Yes | `5432` | Host port mapped to Postgres container. |
| `DB_USER` | Yes | `rubricai` | PostgreSQL username. |
| `DB_PASSWORD` | Yes | `change_me` | Replace with your local DB password. |
| `REDIS_HOST` | Yes | `localhost` | Redis host (container exposes `6379`). |
| `JWT_SECRET` | Yes | *(generate 32+ chars)* | Backend refuses to start if `< 32` characters. Example: `openssl rand -base64 48`. |
| `JWT_TTL_MINUTES` | Yes | `60` | Access token lifetime. |
| `FRONTEND_ORIGIN` | Yes | `http://localhost:5173` | Allowed CORS origin for the React app. |
| `CONFIDENCE_THRESHOLD` | Optional | `0.65` | Below this, evaluations route to `NEEDS_REVIEW`. |
| `GAP_THRESHOLD` | Optional | `0.35` | Above this gap (`\|llmRatio - expectedRatio\|`), routes to `NEEDS_REVIEW`. |
| `SIGNAL_WEIGHTS` | Optional | `semantic=0.67,keyword=0.33` | Independent expected-score weights. |
| `LLM_PROVIDER` | Non-mock only | `openai` | Only `"openai"` (OpenAI-compatible HTTP API) is accepted. |
| `LLM_BASE_URL` | Non-mock only | `https://api.openai.com/v1` | Base URL for chat & embeddings API. |
| `LLM_API_KEY` | Non-mock only | — | Not needed when running with the `mock` profile. |
| `LLM_MODEL` | Non-mock only | — | Chat model name (not needed in `mock` profile). |
| `EMBEDDING_MODEL` | Non-mock only | — | Embedding model name (not needed in `mock` profile). |
| `EMBEDDING_DIMENSION` | Non-mock only | `1536` | Must match `vector(N)` in Flyway `V1` migration. |

> **Frontend API URL:** The frontend defaults to `http://localhost:8080`. If you run the backend on a different port (e.g. `8081`), set `VITE_API_URL=http://localhost:8081` before running `npm run dev` or inside `frontend/.env.local`.

---

## 3. Start Databases (PostgreSQL + pgvector & Redis)

From the repository root (with Docker running):

```powershell
docker compose up -d --wait
```

Verify both containers are healthy (`postgres` and `redis`). To stop them later:

```powershell
docker compose down
# Add -v to wipe the database volume:
# docker compose down -v
```

---

## 4. Start the Backend

### Option A: Demo / Mock Mode (No LLM API Key Required)
Runs deterministic mock grading and seeds a sample exam (`"Operating Systems: Mid-Term"`, 3 questions, 10 criteria, 8 submissions):

**Windows (PowerShell):**
```powershell
cd backend
./mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=mock" "-Dspring-boot.run.arguments=--rubricai.demo.seed=true"
```

**macOS / Linux:**
```bash
cd backend
./mvnw spring-boot:run -Dspring-boot.run.profiles=mock -Dspring-boot.run.arguments="--rubricai.demo.seed=true"
```

### Option B: Live OpenAI-Compatible LLM Mode
Ensure `LLM_API_KEY`, `LLM_MODEL`, and `EMBEDDING_MODEL` are set in `.env`, then run without the `mock` profile:

```powershell
cd backend
./mvnw.cmd spring-boot:run
```

Verify the backend health endpoint returns `{"status":"UP"}`:
```text
http://localhost:8080/actuator/health
```

---

## 5. Start the Frontend

Open a second terminal from the repository root:

```powershell
cd frontend
npm ci
npm run dev
```

Open **`http://localhost:5173`** in your browser.

> If `npm ci` fails because `npm install` hasn't been run for your platform, use `npm install`.

---

## 6. Seeded Demo Accounts

When started with `mock` profile + `--rubricai.demo.seed=true`, the login screen includes quick-fill **Use demo account** buttons using these credentials:

| Role | Email | Password |
|---|---|---|
| **Teacher** | `teacher@rubricai.demo` | `DemoPassword123!` |
| **Student 1** | `student1@rubricai.demo` | `DemoPassword123!` |
| **Student 2** | `student2@rubricai.demo` | `DemoPassword123!` |

---

## 7. Run Tests & Production Builds

**Backend unit + Testcontainers integration tests** (requires Docker running; uses isolated containers, leaving your compose DB untouched):
```powershell
cd backend
./mvnw.cmd verify
```

**Frontend TypeScript check + production bundle:**
```powershell
cd frontend
npm run build
```

---

## 8. Troubleshooting

- **Port `5432` already in use:** Change `POSTGRES_PORT=5433` and update `DB_URL=jdbc:postgresql://localhost:5433/rubricai` in `.env`.
- **Backend fails on startup about `JWT_SECRET`:** Ensure `JWT_SECRET` in `.env` is at least 32 characters (not `REPLACE_ME`).
- **Tests fail connecting to Docker:** Start Docker Desktop / Docker daemon before running `./mvnw.cmd verify`.
- **Port `8080` already in use:** Start backend with `--server.port=8081` and start Vite with `VITE_API_URL=http://localhost:8081`.
