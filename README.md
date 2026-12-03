# Shreenidhi Microfinance

Loan management for business (shop) loans and centre-based group loans. This is the new platform, built to the
target design: one login, action-based permissions, one money ledger shared by both loan types, three database
schemas.

## Quick start
```bash
cp .env.example .env                                   # set local passwords
docker compose -f infra/docker-compose.yml --env-file .env up -d   # MySQL 8.4 with sn_core, sn_business, sn_group
cd backend && ./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
cd frontend && npm ci && npm run dev                   # http://localhost:5173
```
Health check: `GET http://localhost:8080/actuator/health`.

## Documents
- [Developer setup](docs/developer-setup.md) — start here
- [Architecture](docs/architecture.md)
- [Order of work](docs/order-of-work.md)
- [Decisions](docs/decisions.md)
- [Legacy reference map](docs/legacy-reference.md)
- Feature specs: `docs/features/T-xx-*/spec.md`

## Branches
`main` ← `develop` ← `feature/T-xx-<slug>`. Pull requests go to `develop`; checks must pass before merge.
