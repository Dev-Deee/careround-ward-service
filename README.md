# careround-ward-service

Wards, shifts, attendance, charge nurses and handovers. HTTP 8083, gRPC 9093, DB `careround_ward_db`.

- **REST:** `/api/v1/wards`, `/api/v1/shift-definitions`, `/api/v1/staffing-requirements`, `/api/v1/attendance`,
  `/api/v1/charge-assignments`, `/api/v1/charge-succession`, `/api/v1/handovers`.
- **Staffing rules:** `POST /api/v1/staffing-requirements` answers 409 when a rule for the same scope, ward, role and
  shift exists, whatever its ratio or floor. `GET /api/v1/staffing-requirements` lists every rule (both: ADMIN with
  `MANAGE_SYSTEM_CONFIG`). If the data holds duplicates anyway, the highest result counts and a WARN is logged.
- **Ward phone:** `phone` is optional on a ward: in `POST /api/v1/wards`, or `PUT /api/v1/wards/{publicId}/phone` `{"phone": "..."}`
  (ADMIN with `MANAGE_SYSTEM_CONFIG`; null or empty removes it).
- **gRPC server (9093):** `WardVerificationService.WardExists` (by ward `publicId`; used by auth, patient and round to
  verify ward ids), `ChargeVerificationService.IsActiveChargeNurse` (round, care-task) and
  `ChargeVerificationService.GetActiveChargeNurse` (`ward_id` → `{found, nurse_id}`; malformed id → `INVALID_ARGUMENT`;
  used by notification-service to send medication-overdue alerts to the charge nurse).
- `StaffDutyService.EndDuty` (auth-service, when an account is switched off) clocks the person out; while they hold charge it changes
  nothing and names the wards.
- **gRPC clients:** patient-service (`GetAdmittedCount`, ward census), user-service (`GetMostSeniorNurse`), auth-service
  (`GetStaffAccount`: an admin can give charge only to an active nurse assigned to that ward; 409 otherwise, 503 without an answer).
- **Time zone:** shift times are Lagos time (`app.hospital.time-zone`), also in a container that runs in UTC.
- **Scheduled:** `ChargeSuccessionScheduler` (fills a vacant charge role when its window closes).
- The ward id used across services is the ward's **publicId**.

## Read side

Paged lists use `page` (0-based) and `size` (default 20, max 100; larger is clamped) and return
`{items, page, size, total}`.

| Endpoint | Who | Notes |
|---|---|---|
| `GET /api/v1/attendance?wardId&status&role&page&size` | ADMIN, or the ward's active charge nurse | `status` `CLOCKED_IN`/`CLOCKED_OUT`, `role` `NURSE`/`DOCTOR`, both optional. Newest `clockInAt` first. Items add `staffRole`. |
| `GET /api/v1/attendance/mine` | NURSE, DOCTOR | The caller's own open record (with `shiftId`), or 204 when not clocked in. |
| `GET /api/v1/charge-succession?wardId` | a nurse clocked in on the ward | `{wardId, open, openedAt, claimBy, absentNurseId}`. `open` = the charge nurse did not clock in and any nurse here may claim charge; after `claimBy` the most senior one gets it. Giving charge to someone, or the missing nurse clocking in, closes it. |
| `GET /api/v1/handovers?wardId&status&page&size` | ADMIN, or the ward's active charge nurse | `status` `PENDING`/`HANDED_OVER`. Newest `initiatedAt` first. |
| `GET /api/v1/handovers/{publicId}` | the outgoing/incoming nurse named on it, the ward's active charge nurse, or ADMIN | Handover plus shift names and `notes [{id, patientId, note, urgency}]`, URGENT → WATCH → ROUTINE. |
| `GET /api/v1/wards?page&size` | any authenticated | With `page` or `size`: the envelope, sorted by name (the database's `en_US` collation, which ignores spaces at the first level). Without either: the old bare array (**deprecated**, kept for existing callers). |
| `GET /api/v1/wards/audit?wardId&actorId&action&from&to&page&size` | ADMIN with `VIEW_AUDIT_LOGS` | Changes of charge (`CHARGE_GRANTED`, `CHARGE_TRANSFERRED`, `CHARGE_CLAIMED`, `CHARGE_AUTO_ASSIGNED`) and staffing overrides (`COVERAGE_GATE_OVERRIDE`), accounts switched off (`ACCOUNT_SWITCHED_OFF`), ward phone numbers (`WARD_PHONE_CHANGED`), newest first. Read only. |

Unknown ward → 404; a non-supervisor → 403; missing `wardId` or a bad enum → 400.

**PRD path → built path.**

| PRD | Built |
|---|---|
| `GET /wards/{wardId}/handover` (shift handover view) | `GET /api/v1/handovers?wardId=` + `GET /api/v1/handovers/{publicId}` |
| `GET /admin/wards`, `GET /admin/wards/{id}` | `GET /api/v1/wards?page=&size=`, `GET /api/v1/wards/{publicId}` |
| — (who is on duty) | `GET /api/v1/attendance?wardId=&status=CLOCKED_IN` |

## Errors

Every error uses the body `{"status", "error", "message", "timestamp"}`.

- A path no endpoint maps (e.g. a collection root with a trailing slash, or a wrong sub-path) → **404**
  `No endpoint <METHOD> <path>`. A wrong HTTP method on a mapped path → 405, unsupported content type → 415,
  malformed JSON → 400.
- Anything unexpected → 500 with a generic message; the exception is logged at ERROR with its stack trace.

## Environment variables

Copy `.env.example` to `.env` (gitignored) and fill in real values. `main()` loads `.env` into system properties;
plain environment variables work too.

| Variable | Purpose |
|---|---|
| `DB_USERNAME` | Postgres user (infra of careround-api-gateway: careround-postgres) |
| `DB_PASSWORD` | Postgres password |
| `JWT_PUBLIC_KEY` | RSA public key used to verify access tokens; same value in every service. PEM on one line, `|` for newlines |
| `KAFKA_BOOTSTRAP_SERVERS` | Kafka (infra of careround-api-gateway: careround-kafka) |
| `WARD_GRPC_BIND_ADDRESS` | address the gRPC server (9093) listens on; default `127.0.0.1`, this machine only. The calls carry no login: never publish the port |

## Run

Needs the infrastructure of careround-api-gateway (`infra/bootstrap.sh`: Postgres, Kafka, Redis) and a `.env`.

```bash
./mvnw clean package -DskipTests && java -XX:+ExitOnOutOfMemoryError -jar target/careround-ward-service-0.0.1-SNAPSHOT.jar
```

The whole system in containers: `careround-api-gateway/infra/up.sh`. After an `OutOfMemoryError` the service exits; its container is then started again.

**Database schema.** Flyway owns it (`src/main/resources/db/migration`); Hibernate only checks that it fits and the service does not start if it does not.
Change it with a new `V<n>__<what>.sql`, never by editing one that has run. A database from before Flyway is taken over as version 1 at the first start. Missing columns are no longer added by themselves: first run the last
version without Flyway once (`git log` before phase 12), with the manual SQL this README names, then this one.
If the service runs as a user who may not alter tables, set `DB_MIGRATION_USERNAME` and `DB_MIGRATION_PASSWORD` to the owner. Before the first start on an
empty database the owner has to run `ALTER DEFAULT PRIVILEGES GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO <service user>`.


Clients reach the REST API through the gateway on `http://localhost:8080`; the service port also works directly.
