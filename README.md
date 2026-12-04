# multi-tenant-billing
Multi-tenant SaaS subscription billing engine with plans, proration, invoices, dunning &amp; webhooks (Spring Boot)

[![CI](https://github.com/Chebh/multi-tenant-billing/actions/workflows/ci.yml/badge.svg)](https://github.com/Chebh/multi-tenant-billing/actions/workflows/ci.yml)

For a complete simulated billing flow, see the [walkthrough](docs/walkthrough.md).

## PostgreSQL

The application uses Java 25, Spring Boot 4.2.0 and Flyway 12.11.0 (managed by Spring Boot).
Docker Compose and integration tests both use PostgreSQL 16 (`postgres:16-alpine`).
From PowerShell, set a local development password and start the database:

```powershell
$env:POSTGRES_PASSWORD = 'choose-a-local-password'
$env:DATABASE_PASSWORD = $env:POSTGRES_PASSWORD
$env:JWT_JWK_SET_URI = 'https://your-identity-provider/.well-known/jwks.json'
$env:JWT_ISSUER = 'https://your-identity-provider/'
$env:JWT_AUDIENCE = 'multi-tenant-billing'
$env:WEBHOOK_ENCRYPTION_KEY = '<base64-encoded random 32-byte key>'
docker compose up -d
docker compose ps
.\gradlew.bat bootRun
```

For Bash:

```bash
export POSTGRES_PASSWORD='choose-a-local-password'
export DATABASE_PASSWORD="$POSTGRES_PASSWORD"
export JWT_JWK_SET_URI='https://your-identity-provider/.well-known/jwks.json'
export JWT_ISSUER='https://your-identity-provider/'
export JWT_AUDIENCE='multi-tenant-billing'
export WEBHOOK_ENCRYPTION_KEY='<base64-encoded random 32-byte key>'
docker compose up -d
docker compose ps
./gradlew bootRun
```

By default, the API validates RS256 JWTs against the configured issuer's JWKS. Set the JWKS URI,
issuer, and audience before starting. Tenant-scoped access tokens must include a `tenant_id` UUID
claim and the request must send the same value in `X-Tenant-ID`. Tenant provisioning requires the
`billing:admin` scope. Tenant-owned JPA entities use Hibernate's tenant discriminator, and tenant
context is cleared after each request.

The walkthrough's locally signed HS256 tokens are development-only. To use them, set
`JWT_SECRET` to a Base64-encoded random key of at least 32 bytes and start with the `local` Spring
profile (for example, `.\gradlew.bat bootRun --args='--spring.profiles.active=local'`). The local
profile is not enabled by default; a production deployment must use the issuer's JWKS.
Webhook signing secrets are encrypted with AES-256-GCM using `WEBHOOK_ENCRYPTION_KEY`; use a
separate key from `JWT_SECRET`, keep it in a secret manager, and back it up with the database.
To rotate it, deploy a new `WEBHOOK_ENCRYPTION_KEY` alongside
`WEBHOOK_ENCRYPTION_KEY_PREVIOUS` set to the old current key. New secrets are encrypted with the
current key; reads try the current key and then the previous key. Keep the previous key configured
while any stored endpoint secret was encrypted with it; this application does not re-encrypt
ciphertext just by reading it.
Legacy plaintext webhook secrets are encrypted during application startup. The webhook delivery
client resolves public addresses again for each new connection and pins the resolved addresses for
that connection, rejects private/reserved ranges, and does not follow redirects. Deployments should
also restrict outbound traffic to HTTPS and block private, link-local, and cloud-metadata networks
at the network boundary.
Requests may supply `X-Request-ID`; valid IDs are echoed and added to MDC for logs, while invalid
values are replaced with a generated UUID. Console logs include both tenant and correlation IDs.
Tenant provisioning, plan changes, subscription lifecycle and pricing changes, invoice creation,
payment outcomes, and webhook endpoint changes are recorded in the tenant-scoped audit log without
persisting payload secrets.

OpenAPI 3 is served at `/v3/api-docs`; Swagger UI is available at `/swagger-ui/index.html` and
requires an authenticated token.

## Metrics

The authenticated `/actuator/prometheus` endpoint exposes these billing metrics:

| Metric | Type | Meaning |
| --- | --- | --- |
| `billing.renewal.lag` | Timer | Time from a renewal becoming due to its processing |
| `billing.webhook.delivery` | Counter (`result=success\|failure`) | Outcome of each delivery attempt |
| `billing.payment` | Counter (`result=success\|failure`) | Outcome of each payment attempt |
| `billing.invoice.open.age` | Timer | Age since issue of open and past-due invoices, sampled during dunning runs |

Micrometer renders dotted metric names in Prometheus format with underscores. Configure the
scraper to use `/actuator/prometheus` and provide an authenticated application token.

## Alerts

The lock-protected alert evaluator writes warning logs prefixed with `billing.alert` when a
renewal has not completed for two hours, webhook failures exceed 20% for 15 minutes, or an
open invoice is past due. Each condition logs when it becomes active and can log again after it
clears and recurs. Payment failures emit an immediate `billing.alert payment.failure` warning.
`BILLING_ALERTS_CRON` overrides the default one-minute evaluation schedule.

## Write rate limits

Subscription creation, invoice payment attempts and retries, and webhook registration allow 100
writes per tenant in any rolling 60-second window. The 101st request returns `429 Too Many Requests`,
problem details, and a `Retry-After` header; limits are shared across application instances using PostgreSQL.

The initial management endpoints are:

| Method | Path | Purpose |
| --- | --- | --- |
| `POST` | `/api/v1/tenants` | Provision a tenant (`billing:admin`); accepts `Idempotency-Key` |
| `GET`, `PUT` | `/api/v1/tenants/me` | Read or update the authenticated tenant |
| `PATCH` | `/api/v1/tenants/me/status` | Update tenant status |
| `GET`, `POST` | `/api/v1/plans` | List or create plans for the authenticated tenant; POST accepts `Idempotency-Key` |
| `GET`, `PUT` | `/api/v1/plans/{id}` | Read or update a tenant plan |
| `PATCH` | `/api/v1/plans/{id}/archive` | Archive a plan |
| `PATCH` | `/api/v1/plans/{id}/activate` | Reactivate a plan |
| `POST`, `GET` | `/api/v1/subscriptions` | Create or retrieve a subscription; POST accepts `Idempotency-Key` |
| `POST` | `/api/v1/subscriptions/{id}/usage-records` | Record usage for usage-priced subscriptions; requires `Idempotency-Key` |
| `PATCH` | `/api/v1/subscriptions/{id}/cancel` | Cancel now or at period end; accepts `Idempotency-Key` |
| `POST` | `/api/v1/subscriptions/{id}/reactivate` | Reactivate a canceled subscription; accepts `Idempotency-Key` |
| `PATCH` | `/api/v1/subscriptions/{id}/plan` | Change plan, optionally invoicing proration immediately; accepts `Idempotency-Key` |
| `PATCH` | `/api/v1/subscriptions/{id}/quantity` | Change seat quantity, optionally invoicing proration; accepts `Idempotency-Key` |
| `POST` | `/api/v1/subscriptions/{id}/pause` | Pause an active or trialing subscription; accepts `Idempotency-Key` |
| `POST` | `/api/v1/subscriptions/{id}/resume` | Resume a paused subscription; accepts `Idempotency-Key` |
| `GET` | `/api/v1/invoices/{id}` | Retrieve an invoice and its lines |
| `PATCH` | `/api/v1/invoices/{id}/finalize` | Finalize a draft invoice |
| `PATCH` | `/api/v1/invoices/{id}/void` | Void a draft or open invoice |
| `POST`, `GET` | `/api/v1/invoices/{id}/payment-attempts` | Simulate and list payment attempts; POST accepts `Idempotency-Key` |
| `POST` | `/api/v1/invoices/{id}/write-off` | Write off a past-due invoice (`billing:admin`); requires `Idempotency-Key` |
| `POST` | `/api/v1/invoices/{id}/retry-payment` | Retry payment using the configured simulator (`billing:admin`); requires `Idempotency-Key` |
| `POST`, `GET` | `/api/v1/webhooks` | Register endpoints and list subscriptions (secret shown only at creation) |
| `GET` | `/api/v1/webhooks/deliveries` | List delivery status, response, and retry details |
| `POST` | `/api/v1/webhooks/{id}/disable` | Disable a webhook endpoint |
| `POST` | `/api/v1/webhooks/deliveries/{deliveryId}/retry` | Manually retry a failed delivery |

Flat plans charge once regardless of subscription quantity; per-seat plans multiply the unit
price by quantity. Usage plan `amountMinor` is the price per usage unit. Usage records are
idempotent and billed in the invoice for the completed billing period; periods with no recorded
usage do not produce an invoice. Plan and quantity changes either invoice proration immediately or
carry the adjustment as a separate line on the next renewal invoice. Zero-total and credit invoices
are settled without a payment attempt.

The database listens on `127.0.0.1:5432` and persists in the `postgres_data` Docker volume.
`DATABASE_URL` (a JDBC URL) and `DATABASE_USER` default to `jdbc:postgresql://localhost:5432/billing`
and `billing`. Override them and `DATABASE_PASSWORD` for other deployments. For Compose,
`POSTGRES_DB`, `POSTGRES_USER`, and `POSTGRES_PORT` can be overridden as well; adjust the
application settings to match. PostgreSQL's initialization variables only apply to a new volume.
Use a unique, secure password outside local development and supply it through your deployment's
secret management.

`BillingApplicationTests` uses a PostgreSQL 16 Testcontainer. On PowerShell, run
`$env:JAVA_TOOL_OPTIONS = '-Dbilling.integration=true'; .\gradlew.bat test --no-daemon` with Docker
enabled to exercise migrations, API billing flows, tenant isolation, concurrent idempotent requests,
renewal locking, webhook outbox dispatch, and usage invoicing. CI runs both unit and PostgreSQL
integration tests on pushes and pull requests.
For Bash, run `JAVA_TOOL_OPTIONS='-Dbilling.integration=true' ./gradlew test --no-daemon`.
For nightly database backups and the weekly PostgreSQL 16 restore drill, see
[database operations](docs/database-operations.md).

Flyway owns schema changes: add a new versioned SQL file under `src/main/resources/db/migration`
instead of editing an applied migration. Hibernate validates mappings rather than creating tables.
Tenant-owned tables also enforce PostgreSQL row-level security. The app connects as the separate
non-superuser `DATABASE_USER`; Compose creates it during first database initialization.
Plans and subscriptions are tenant-owned, and composite foreign keys prevent references between
tenants. Tenant-scoped JWTs must match the `X-Tenant-ID` header; Hibernate's tenant discriminator
scopes JPA queries, and tenant context is cleared at request completion. Tenant/plan management,
subscription lifecycle, proration invoices, simulated payment attempts, renewal scheduling, and
dunning retries are implemented. Renewal and dunning jobs run per active tenant. Dunning retries
occur on days 1, 3, 5, and 7 after the first failed attempt; after the fifth failed attempt the
subscription becomes `UNPAID`.
Trial-ending reminders enqueue a webhook event once when the trial expires within three days.
Overdue dunning retries are spaced at least one day apart, even when a job was delayed.

Amounts are represented as integer minor units (`numeric(19,0)` in PostgreSQL and `BigDecimal` in Java).
Proration calculates with `BigDecimal` and rounds each credit and charge to the nearest minor unit
using `HALF_UP` before subtracting them. Tax percentages use `numeric(5,2)` and `BigDecimal`.
Tax also rounds to the nearest minor unit using `HALF_UP`.

Scheduled payment outcomes default to success; set `BILLING_SIMULATED_PAYMENT_SUCCESS=false` to
exercise renewal failures and dunning locally. `BILLING_RENEWAL_CRON` and `BILLING_DUNNING_CRON`
override the default schedules. Webhook domain events are stored transactionally in an outbox and
materialized into durable deliveries by the ShedLock-protected webhook worker. Webhook URLs are
restricted to HTTPS public hosts, deliveries are signed with HMAC-SHA256, and failed deliveries use
exponential retry with a per-endpoint limit. `BILLING_WEBHOOK_RETRY_CRON` overrides the retry
schedule. Renewal, dunning, webhook, and trial reminder jobs use ShedLock. Idempotency is supported
for tenant provisioning, plan creation, subscription creation, lifecycle and plan/quantity changes,
payment attempts, and usage records.
Successful idempotent writes store their response in the same transaction as the mutation.
Reusing a key with a different request returns 409. A key created before response snapshots were
introduced cannot reproduce the original response and returns 409 rather than a later resource state.
