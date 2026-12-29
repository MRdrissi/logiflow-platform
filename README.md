# LogiFlow Platform

AI-powered delivery management platform based on
microservices and event-driven architecture.

## Project

Academic project (PFA).

## Status

Under development. The current increment covers delivery requests, driver management
and automatic assignment. The execution of the deliveries comes with EPIC-04.

## Quick Start

Requires Docker Desktop. Create `.env` from `.env.example`, then follow the
[startup guide](docs/epics/epic-01/README.md#startup).

```powershell
docker compose up -d --build
```

| Application | URL |
|---|---|
| Flutter Web (clients and drivers) | http://localhost:6062 |
| Next.js administration | http://localhost:6063 |
| API Gateway | http://localhost:6064 |
| Keycloak | http://localhost:6061 |
| Eureka | http://localhost:8761 |
| Mailpit (driver invitations) | http://localhost:8025 |

## Documentation

- [Project specifications](docs/specs.md)
- [Design system](docs/design.md)
- [Conventions](docs/conventions/)
- [EPIC-01 overview](docs/epics/epic-01/README.md)
- [EPIC-02 overview](docs/epics/epic-02/README.md)
- [EPIC-03 overview](docs/epics/epic-03/README.md)
