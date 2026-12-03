# US-01-01 — Monorepo & Docker Compose Infrastructure

## 1. Objective

Initialize the LogiFlow monorepo and provide a reproducible
Docker-based development environment.

## 2. Repository Structure

```text
logiflow-platform/
├── backend/
│   └── api/
├── mobile/
├── admin/
├── infra/
├── docs/
├── tests/
├── .env.example
├── .gitignore
├── compose.yaml
└── README.md
```

Git conventions are defined in `docs/conventions/git.md`.

## 3. Technical Stack

| Component | Technology |
|---|---|
| Backend | Spring Boot 4.2.0 |
| Java | 17 LTS |
| Build tool | Maven Wrapper 3.10.2 |
| Containerization | Docker |
| Orchestration | Docker Compose |

## 4. Docker Infrastructure

- Project: `logiflow`
- Service: `api`
- Image: `logiflow-api:local`
- Network: `sda-net` (bridge)
- API port: `6060` (configurable host port)
- Reserved volumes: `oracle-data`, `keycloak-data`

The API uses a multi-stage Dockerfile:

- Build stage: Eclipse Temurin JDK 17 and Maven Wrapper.
- Runtime stage: Eclipse Temurin JRE 17 and executable JAR.
- Non-root execution (UID/GID 10001).
- Automatic healthcheck through Spring Boot Actuator.

## 5. Environment Configuration

Create the local configuration:

```powershell
Copy-Item .env.example .env
```

Default configuration:

```dotenv
API_PORT=6060
```

The `.env` file is excluded from Git.
Only `.env.example` is versioned.

## 6. Execution

Run all commands from the repository root.

### Validate configuration

```powershell
docker compose config --quiet
```

### Start or rebuild

```powershell
docker compose up -d --build --wait
```

### Check services

```powershell
docker compose ps
curl.exe -i http://localhost:6060/actuator/health
```

Expected response: HTTP 200 with `"status": "UP"`.

### Inspect logs

```powershell
docker compose logs -f api
```

### Stop services

```powershell
docker compose stop
```

### Remove containers and network

```powershell
docker compose down
```

## 7. Validation

| Check | Expected result |
|---|---|
| Maven tests | No failures |
| Docker Compose configuration | Valid |
| Docker image build | Successful |
| API container | Healthy |
| Actuator endpoint | HTTP 200 / UP |
| Runtime Java version | 17 |
| Container user | Non-root |
| Docker network | sda-net |
| Local secrets | Excluded from Git |
