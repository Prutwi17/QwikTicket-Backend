# QwikTicket

A movie/theatre ticket booking platform built with **Java 17 + Spring Boot 3 + MySQL 8 + React**, focused on the parts of a booking system that are genuinely hard:

- **Real-time seat availability** — a live seat map pushed over WebSocket, with polling as a fallback.
- **Temporary seat locking** — seats are held for 5 minutes while the customer pays, then automatically reclaimed.
- **Concurrent-safe booking** — 100 users pressing *Book* on the same seat produces exactly one booking.
- **Transparent pricing** — ticket price, convenience fee and GST (CGST/SGST) itemised before payment, and the same arithmetic reused for the refund.
- **Clear cancellation** — eligibility, charge, tax returned and net refund shown as separate numbers.
- **Instant digital tickets** — one QR code per seat.
- **Independent cinemas** — owners register their own theatres, screens, pricing policy and showtimes.

---

## The concurrency design

This is the interesting part, and it is deliberately enforced by the database rather than by application code.

### Layer 1 — pessimistic row locks, in a deterministic order

Every operation that touches a set of seats starts with:

```sql
SELECT * FROM show_seats WHERE show_id = ? AND seat_id IN (...)
ORDER BY seat_id
  FOR UPDATE
```

Two transactions asking for overlapping seats therefore acquire the locks in the same
order and queue, instead of each holding one seat and waiting for the other — which is
what turns a potential deadlock into simple serialisation.

### Layer 2 — a unique index that only one transaction can win

```sql
CREATE TABLE seat_reservations (
    show_seat_id BIGINT NOT NULL,
    booking_id   BIGINT NOT NULL,
    UNIQUE KEY uq_seat_reservation (show_seat_id)
)
```

A row exists here **exactly while a seat is occupied**. If two transactions both believe
they won the race, both insert — MySQL accepts one and rejects the other, and the loser
rolls back with a clean `409`. Application-level `if (available)` checks cannot give you
this guarantee; only the database can.

The row is deleted when a seat returns to the pool (cancellation or hold expiry), so a
freed seat can be sold again without ever weakening the guarantee.

### Layer 3 — an optimistic `version` column

`show_seats.version` catches any unexpected concurrent write and raises a conflict
instead of silently overwriting.

### On top of that

- **Seat locks** live in `seat_locks` with `UNIQUE(show_seat_id)`, an expiry timestamp,
  and a token so a client can renew its own hold.
- **Idempotency keys** on `POST /api/bookings` mean a network retry returns the original
  booking rather than creating a second one.
- **A scheduler** sweeps expired locks and unpaid holds every 15 s, so an abandoned
  checkout releases its seats within seconds.

---

## Running it

### Prerequisites

- JDK 17
- MySQL 8 running on `localhost:3306`
- Maven — or just use the bundled wrapper (`./mvnw` / `mvnw.cmd`, downloads Maven 3.9.8 on first use)

### 1. Backend

```powershell
cd QwikTicket-Backend
.\mvnw.cmd spring-boot:run     # or: mvn spring-boot:run
```

Run the test suite and the end-to-end API smoke test:

```powershell
.\mvnw.cmd test                # 12 tests: lock/reservation concurrency + pricing
.\smoke-test.ps1               # login → lock → book → pay → QR → cancel → refund
```

Configuration lives in `src/main/resources/application.yml`. Override with environment
variables if needed:

| Variable | Default |
|---|---|
| `MYSQL_URL` | `jdbc:mysql://localhost:3306/qwikticket?createDatabaseIfNotExist=true...` |
| `MYSQL_USER` | `root` |
| `MYSQL_PASSWORD` | `Mysql@2003` |
| `JWT_SECRET` | dev secret (override in production) |
| `CORS_ALLOWED_ORIGINS` | `http://localhost:5173,http://127.0.0.1:5173` |
| `RAZORPAY_KEY_ID` | *(empty — demo gateway used instead)* |
| `RAZORPAY_KEY_SECRET` | *(empty)* |

**Razorpay (real payments).** Create API keys at
[dashboard.razorpay.com → Settings → API Keys](https://dashboard.razorpay.com/app/keys) (start
with **test keys**), then export them before booting:

```powershell
$env:RAZORPAY_KEY_ID = "rzp_test_xxxxxxxx"
$env:RAZORPAY_KEY_SECRET = "xxxxxxxxxxxxxxxx"
.\mvnw.cmd spring-boot:run
```

With both keys set, checkout switches to real Razorpay Checkout (UPI / cards / netbanking):
the server creates the order priced from the booking, and before any seat flips to `BOOKED` it
verifies the HMAC signature **and** re-fetches the order from Razorpay to confirm
receipt/amount/status. With keys blank the app reports `razorpayConfigured=false` and the UI
falls back to the demo gateway — no code changes either way.

The database is created automatically and migrated by Flyway on first start
(`src/main/resources/db/migration/V1__init_schema.sql`). A demo dataset — three accounts,
two cinemas, three screens and four days of showtimes — is seeded on first run; on every run
an additive catalogue seed fills in the full 30-movie library (Marvel, Nolan, DC, anime,
Hollywood, Bollywood) and three extra cinema owners (`owner3@qwikticket.dev` … `owner5@qwikticket.dev`,
password `owner1234`) with their own theatres and showtimes. Disable both with
`qwikticket.seed.enabled=false`.

API is served at `http://localhost:8080`. The full contract is in [`API.md`](API.md).

**Demo accounts**

| Role | Email | Password |
|---|---|---|
| Customer | `user@qwikticket.dev` | `user1234` |
| Cinema owner | `owner@qwikticket.dev` | `owner1234` |
| Cinema owner | `owner2@qwikticket.dev` … `owner5@qwikticket.dev` | `owner1234` |
| Admin | `admin@qwikticket.dev` | `admin1234` |

### 2. Frontend

```powershell
cd QwikTicket-Frontend
npm install
npm run dev
```

Opens at `http://localhost:5173`.

---

## Project layout

```
QwikTicket-Backend/
├── API.md                     ← the contract both sides are built against
├── src/main/java/com/prutwi/qwikticket/
│   ├── config/                ← security, WebSocket, properties, scheduler, seed
│   ├── common/                ← error model + global exception handler
│   ├── domain/                ← JPA entities and status enums
│   ├── repository/            ← Spring Data, including the FOR UPDATE queries
│   ├── service/               ← the booking/locking/pricing logic
│   ├── controller/            ← REST surface
│   ├── dto/                   ← request/response records
│   ├── realtime/              ← seat event publisher
│   └── security/              ← JWT issue/verify + filter
├── src/main/resources/db/migration/
├── src/test/java/...          ← concurrency + pricing test suites
├── smoke-test.ps1             ← end-to-end API smoke test
└── mvnw / mvnw.cmd            ← Maven wrapper (3.9.8)
```

---

## The booking flow

```
seat map          POST /api/locks            POST /api/bookings         POST /api/bookings/{ref}/pay
   │  ── pick ──▶  │  hold 5 min  │  ── redeem ─▶  │ PENDING_PAYMENT │ ── capture ─▶ │ CONFIRMED + QR │
   │               │              │                │                 │                │                │
   └── GET /api/shows/{id}/seats ◀──────── WebSocket seat events ────────────────────┘
                       ▲
                       └── scheduler reclaims expired holds every 15 s
```

Cancellation is available up to the theatre's cutoff window and returns the seat to the
pool immediately, with the refund recorded against the booking.
