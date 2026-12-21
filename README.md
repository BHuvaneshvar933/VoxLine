# VoxBridge — AI-Powered Video Translation & Subtitle Generation Platform

VoxBridge is a production-minded, backend-heavy platform for uploading videos in one spoken language and generating synchronized, translated subtitles (`.srt` and `.vtt`)—with optional FFmpeg soft/hard subtitle video rendering.

---

## Architecture Overview

```text
React + TypeScript (Vite)
   │  REST + JWT + Multipart Upload + SSE (/events)
   ▼
Spring Boot 3 API & Modular Workers (Java 17)
   ├── PostgreSQL + Flyway (V1..V5: users, videos, jobs, stages, transcripts, subtitles, outbox, rendered)
   ├── Transactional Outbox ──▶ Apache Kafka (KRaft) ──▶ Idempotent Stage Consumers + Retry + *.dlt
   ├── StorageService ────────▶ MinIO (local) / Oracle Cloud Object Storage S3-compatible API (cloud)
   ├── Audio / Video ─────────▶ FFmpeg & FFprobe (16 kHz mono chunking + soft/hard subtitle rendering)
   └── AI Providers ──────────▶ Groq Whisper (transcription) & Groq LLM (context-aware translation)
```

### Backend Package Structure (`backend/src/main/java/com/voxbridge/`)
- `auth` & `user` — Stateless JWT authentication (`HS256`), BCrypt password hashing, ownership-enforced user context
- `video` — Streaming multipart video upload (`mp4`, `mov`, `mkv`) without loading full files into RAM
- `storage` — `StorageService` interface implemented via AWS SDK v2 S3 (`S3StorageService` for MinIO & OCI, `LocalDiskStorageService` for offline tests)
- `job` — `ProcessingJob`, `JobStage`, `JobEvent`, job lifecycle, cancellation, and stage-aware retry
- `audio` — FFmpeg audio normalization (16 kHz mono WAV) and offset-preserving chunking
- `transcription` — `TranscriptionProvider` (`GroqWhisperClient`) + global timestamp shifting + `original.json` artifact
- `translation` — `TranslationProvider` (`GroqLlmClient`) with preceding context window, glossary support, and strict JSON validation
- `subtitle` — Deterministic Java `SubtitleEngine` (2-line/42-char wrap, CPS/duration bounds, non-overlapping cues, `needsReview` flagging), `.srt`/`.vtt` formatters, segment editing & regeneration
- `rendering` — `VideoProcessor` (`FfmpegVideoProcessor`) for switchable soft subtitle tracks (`mov_text`) and hard burned-in subtitles
- `messaging` — Transactional Outbox (`OutboxService`, `OutboxPublisher`), 7 Kafka topics + `.dlt` Dead-Letter Topics, `IdempotencyService` (`processed_events`)
- `notification` — `JobSseRegistry` pushing post-commit job progress over Server-Sent Events (`GET /api/v1/jobs/{jobId}/events`)
- `processing` — `PipelineStageHandlers`, `PipelineOrchestrator`, `JobRecoveryService` (crash recovery), `StageMetricsService` (Micrometer), `ErrorCategory`
- `common` — `GlobalExceptionHandler`, `MdcCorrelationFilter`, per-user `RateLimitFilter`

---

## REST API Reference (`/api/v1`)

| Method | Endpoint | Purpose |
|---|---|---|
| `POST` | `/auth/register`, `/auth/login`, `GET /auth/me` | JWT registration, login, and profile |
| `POST` | `/videos/upload`, `GET /videos`, `GET /videos/{videoId}` | Streaming upload & metadata |
| `POST` | `/jobs`, `GET /jobs`, `GET /jobs/{jobId}` | Create and inspect translation jobs |
| `GET` | `/jobs/{jobId}/progress`, `GET /jobs/{jobId}/events` | Persisted progress & live SSE stream |
| `POST` | `/jobs/{jobId}/retry`, `POST /jobs/{jobId}/cancel` | Resume from failed stage or cancel job |
| `GET` | `/jobs/{jobId}/transcript`, `GET /jobs/{jobId}/translation` | Original and translated segments |
| `PATCH` | `/jobs/{jobId}/segments/{segmentId}` | Edit translated segment text |
| `POST` | `/jobs/{jobId}/subtitles/regenerate` | Regenerate `.srt`/`.vtt` without re-transcribing |
| `GET` | `/jobs/{jobId}/subtitles`, `GET /jobs/{jobId}/download/{fileId}` | List and download `.srt`/`.vtt` |
| `GET` | `/jobs/{jobId}/video` | Authorized video stream for editor preview |
| `POST` | `/jobs/{jobId}/render`, `GET /jobs/{jobId}/rendered`, `GET /jobs/{jobId}/rendered/{renderId}/download` | Soft/hard subtitle video export |

Swagger UI is available at `http://localhost:8080/swagger-ui.html`.

---

## Local Development Setup

### Prerequisites
- **Java 17+** (tested on JDK 21 targeting Java 17; Maven Wrapper `mvnw` / `mvnw.cmd` included)
- **Node.js 20+** & **npm**
- **Docker Desktop** (for PostgreSQL 16, Apache Kafka KRaft, MinIO)
- **FFmpeg & FFprobe** on `PATH` (for live audio extraction and video rendering)
- **Groq API Key** (set `GROQ_API_KEY` in `.env` for live transcription & translation)

### Steps
1. Copy environment template:
   ```powershell
   Copy-Item .env.example .env
   ```
2. Start PostgreSQL, Kafka, and MinIO:
   ```powershell
   docker compose -f infra/docker-compose.yml up -d
   ```
3. Start the Spring Boot backend:
   ```powershell
   cd backend
   .\mvnw.cmd spring-boot:run
   ```
4. Start the React frontend:
   ```powershell
   cd frontend
   npm install
   npm run dev
   ```
   Open `http://localhost:5173`.

---

## Production Deployment (Docker + Oracle Cloud Object Storage)

1. Create an **OCI Object Storage** private bucket (`voxbridge`) and generate **Customer Secret Keys** (S3-compatible access/secret key pair) in your OCI Console.
2. Configure `.env` with `SPRING_PROFILES_ACTIVE=oci`, your OCI S3 compatibility endpoint:
   ```env
   SPRING_PROFILES_ACTIVE=oci
   STORAGE_ENDPOINT=https://<your-namespace>.compat.objectstorage.<region>.oraclecloud.com
   STORAGE_REGION=ap-hyderabad-1
   STORAGE_BUCKET=voxbridge
   STORAGE_ACCESS_KEY=<oci-access-key>
   STORAGE_SECRET_KEY=<oci-secret-key>
   ```
3. Build and start the full containerized stack (`postgres`, `kafka`, `backend` with FFmpeg, `frontend` Nginx SPA + SSE proxy):
   ```powershell
   docker compose -f infra/docker-compose.prod.yml --env-file .env up -d --build
   ```
   The `backend` container includes FFmpeg and runs with `-XX:MaxRAMPercentage=70.0` (configurable via `JAVA_OPTS` for OCI Free Tier memory limits).

---

## Automated Verification

```powershell
# Backend unit, integration, Outbox, EmbeddedKafka, failure-recovery & concurrency tests
cd backend
.\mvnw.cmd test

# Frontend unit tests & TypeScript production bundle
cd ..\frontend
npm test
npm run build
```

## Phase Status
- [x] **Phase 1:** Project foundation, Docker Compose, Flyway `V1` (`users`), JWT auth & security, React dark SaaS auth UI
- [x] **Phase 2:** S3/MinIO storage abstraction, streaming video upload, job creation & ownership enforcement
- [x] **Phase 3:** FFmpeg audio extraction, Groq Whisper & LLM translation, deterministic Java SRT/VTT engine
- [x] **Phase 4:** Kafka event pipeline, Transactional Outbox, idempotency, retries & DLTs
- [x] **Phase 5:** Live SSE updates & interactive subtitle editor
- [x] **Phase 6:** FFmpeg soft/hard subtitle video rendering
- [x] **Phase 7:** Failure-recovery tests, structured MDC logging & metrics
- [x] **Phase 8:** Production Dockerfiles, Nginx SSE proxy & OCI Object Storage cutover
