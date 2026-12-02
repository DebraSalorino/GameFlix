# Changelog

One line per user-visible change, newest first within each date.

## 2026-12-02
- Legacy `POST /register` and `POST /login` with the exact course response bodies (M-02).
- Accounts have a region (US, EU or UK; default US), shown by `/api/users/me` and carried in the login token (M-01).
- An administrator account is created at first start from `ADMIN_EMAIL` and `ADMIN_PASSWORD` (M-07).
- Auth service exposes a public `/actuator/health`.
- Repository skeleton: `auth-service/` copied from `gameflix-auth-service` (17 tests passing), Compose MySQL with one schema and one account per service, `.env.example`.
