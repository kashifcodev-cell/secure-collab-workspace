# Project Rules

## Project Summary

**Quantum-Secure Multi-AI Agent Collaborative Coding Workspace** (Final Year Project) is a web-based coding platform for small distributed teams (5–6 simultaneous editors), students, developers, and freelancers.

Core capabilities from the proposal and use case diagram:
- **Authentication, Access Control & Audit:** Email verification, 2FA (TOTP), passkeys (WebAuthn), OAuth (GitHub/Google), rotating refresh tokens, invite-only projects, role- and file-level permissions (`Owner`, `Admin`, `Developer`, `Freelancer`, `Viewer/Client/Supervisor`), and tamper-resistant hash-chained audit logs.
- **Real-Time IDE, Files, GitHub, Comms & Tasks:** Monaco-based browser editor with live Yjs multi-cursor editing, file/folder manager with version history and ZIP backup, GitHub integration (OAuth, App, PRs, webhooks), WebRTC voice/video/screen sharing, chat, shared notes, task board with prerequisites/Gantt view, notifications, and explainable team contribution analytics (PDF/Excel/CSV export).
- **Multi-Agent AI Developer & Supporting AI Suite:** A 6-agent pipeline (Planner, Coder, Tester, Fixer, Security, Reviewer) that generates code from a text prompt or UI screenshot with human approval (Accept / Edit / Reject), plus supporting AI tools (RAG assistant, code review, performance analysis, auto tests/docs, merge-conflict resolver, meeting intelligence).
- **Sandboxed Execution & DevSecOps CI/CD:** Resource-limited code execution sandbox, secret/vulnerability scanning (e.g., Gitleaks, Semgrep, Trivy), CI/CD merge gates, and preview deployments.
- **Defense in Depth, Post-Quantum Security & Subscriptions:** Encrypted secret vault, runtime monitoring/anomaly detection, continuous behavior-based authentication, prompt-injection defense, automated incident response, hybrid post-quantum cryptography (`ML-KEM` + `ML-DSA` alongside `X25519` / `AES-256`), and a subscription model (Free tier: 30-day multi-agent AI trial and 20 sandbox runs/day; test-mode billing only).

## Tech Stack & Folder Structure

| Folder | Technology | Responsibility |
| --- | --- | --- |
| `frontend/` | React + TypeScript | Web UI, IDE (Monaco), real-time collaboration client, dashboards |
| `backend/` | Spring Boot with Java 25 | Core REST API, auth, RBAC, files, tasks, GitHub integration, audit logs, billing/quotas |
| `sync-service/` | Node.js with Yjs | Real-time CRDT document synchronization and presence over WebSockets |
| `ai-service/` | FastAPI with Python 3.12 | Multi-agent AI developer, supporting AI/ML endpoints, anomaly/security analysis |
| *(infrastructure)* | PostgreSQL & Redis (Docker Compose) | Primary relational database (`PostgreSQL`), caching/sessions/queues (`Redis`) |

## Working Rules

1. **One small task at a time:** Break features into small, focused steps. Finish and verify one step before starting the next.
2. **Show a plan before changing files:** Always share a brief plan listing what will change and wait for approval before creating, editing, or deleting files.
3. **Never write real passwords or API keys in code:** Use environment variables (`.env`, excluded from Git) and `.env.example` with safe placeholder values only.
4. **Explain each change in simple English:** After any change, clearly describe what was done and why in plain, easy-to-understand language.

## Lightweight Setup Guidelines (8 GB RAM)

The development machine has **8 GB RAM**, so keep local resource usage minimal:
- **Start only what you need:** Do not run all services at once unless the current task requires it. For most tasks, run only PostgreSQL + Redis in Docker Compose plus the single service being worked on.
- **Defer heavy tools:** Keep heavy optional components from the proposal (such as Prometheus, Grafana, Loki, Falco, Kubernetes, gVisor, MinIO, or local LLMs via Ollama) disabled or mocked during local development. Use free-tier cloud APIs or mock responses for AI testing when possible.
- **Use lightweight containers and limits:** Prefer slim/alpine Docker images (e.g., `postgres:alpine`, `redis:alpine`) and configure modest container memory limits in Docker Compose.
- **Limit runtime memory:** Run the Spring Boot backend with conservative JVM heap flags (e.g., `-Xms128m -Xmx512m`) and avoid running multiple heavy IDEs, browsers, or dev watchers simultaneously.
- **Avoid extra background processes:** Stop containers and dev servers with `docker compose stop` / `Ctrl+C` when switching tasks.
