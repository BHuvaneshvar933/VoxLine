# VoxBridge — AI-Powered Video Translation & Subtitle Generation Platform

VoxBridge is an asynchronous, event-driven video translation and subtitle generation platform built with **Java 17 + Spring Boot 3**, **React + TypeScript**, **PostgreSQL**, **Apache Kafka**, **MinIO / Oracle Cloud Object Storage**, **FFmpeg**, and **Groq AI APIs**.

## Architecture Overview

- **Backend (`backend/`)**: Modular Spring Boot 3 application organized by domain (`auth`, `user`, `video`, `job`, `audio`, `transcription`, `translation`, `subtitle`, `rendering`, `storage`, `messaging`, `notification`, `common`).
- **Frontend (`frontend/`)**: React + TypeScript + Vite + Tailwind CSS + TanStack Query + React Router.
- **Infrastructure (`infra/docker-compose.yml`)**: PostgreSQL 16, Apache Kafka (KRaft mode), and MinIO (S3-compatible object storage).

## Phase 1 Setup (Foundation & Authentication)

### 1. Environment Variables
```powershell
Copy-Item .env.example .env
```

### 2. Start Local Infrastructure
Ensure Docker Desktop is running, then start PostgreSQL, Kafka, and MinIO:
```powershell
docker compose -f infra/docker-compose.yml up -d
```

### 3. Run the Backend
```powershell
cd backend
.\mvnw.cmd spring-boot:run
```
- API base URL: `http://localhost:8080/api/v1`
- Swagger UI: `http://localhost:8080/swagger-ui.html`
- Health check: `http://localhost:8080/actuator/health`

### 4. Run the Frontend
```powershell
cd frontend
npm install
npm run dev
```
- Frontend URL: `http://localhost:5173`

### 5. Run Tests
```powershell
cd backend
.\mvnw.cmd test

cd ..\frontend
npm test
npm run build
```

## Phase Status
- [x] **Phase 1:** Project foundation, Docker Compose, Flyway `V1` (`users`), JWT auth & security, React dark SaaS auth UI
- [ ] **Phase 2:** S3/MinIO storage abstraction, streaming video upload, job creation & ownership enforcement
- [ ] **Phase 3:** FFmpeg audio extraction, Groq Whisper & LLM translation, deterministic Java SRT/VTT engine
- [ ] **Phase 4:** Kafka event pipeline, Transactional Outbox, idempotency, retries & DLTs
- [ ] **Phase 5:** Live SSE updates & interactive subtitle editor
- [ ] **Phase 6:** FFmpeg soft/hard subtitle video rendering
- [ ] **Phase 7:** Failure-recovery tests, structured MDC logging & metrics
- [ ] **Phase 8:** Production Dockerfiles & OCI Object Storage cutover
