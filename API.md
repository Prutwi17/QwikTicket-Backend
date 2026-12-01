# QwikTicket — API contract (v1)

Base URL: `http://localhost:8080`
Auth: `Authorization: Bearer <accessToken>`
Idempotency: `Idempotency-Key: <uuid>` on `POST /api/bookings`

All responses are JSON. Errors always look like:

```json
{ "timestamp": "…", "status": 409, "error": "Conflict", "message": "Seat A-05 was just booked by someone else." }
```

---

## 1. Auth — `/api/auth`

| Method | Path | Auth | Body | Returns |
|---|---|---|---|---|
| POST | `/register` | public | `{fullName, email, password(≥8), phone?, role?}` `role` = `CUSTOMER`\|`OWNER` | `201 AuthResponse` |
| POST | `/login` | public | `{email, password}` | `AuthResponse` |
| POST | `/refresh` | public | `{refreshToken}` | `AuthResponse` |
| GET | `/me` | user | — | `UserDto` |

```ts
type AuthResponse = { accessToken: string; refreshToken: string; expiresIn: number; user: UserDto }
type UserDto = { id: number; fullName: string; email: string; phone?: string; role: "ADMIN"|"OWNER"|"CUSTOMER" }
```

Demo accounts (seeded): `user@qwikticket.dev / user1234`, `owner@qwikticket.dev / owner1234`, `admin@qwikticket.dev / admin1234`.

---

## 2. Catalogue — public, no auth

| Method | Path | Query | Returns |
|---|---|---|---|
| GET | `/api/movies` | `phase?` = `NOW_SHOWING`\|`COMING_SOON`\|`ALL` | `MovieDto[]` |
| GET | `/api/movies/{id}` | | `MovieDto` |
| GET | `/api/movies/{id}/shows` | `date?` `YYYY-MM-DD` | `ShowDto[]` |
| GET | `/api/theatres` | `city?` | `TheatreDto[]` (approved only) |
| GET | `/api/theatres/cities` | | `string[]` |
| GET | `/api/theatres/{id}` | | `TheatreDto` |
| GET | `/api/theatres/{id}/screens` | | `ScreenDto[]` |
| GET | `/api/theatres/{id}/shows` | `date?` | `ShowDto[]` |
| GET | `/api/shows/{id}` | | `ShowDto` |

```ts
type MovieDto = { id; title; description?; durationMinutes; genres?; languages?; certificate?;
                  rating?; posterUrl?; backdropUrl?; releaseDate?; phase? }

type ShowDto = { id; movieId; movieTitle; moviePosterUrl?; movieDurationMinutes;
                 screenId; screenName; theatreId; theatreName; city;
                 startTime; endTime; basePrice; status: "SCHEDULED"|"CANCELLED"|"COMPLETED";
                 totalSeats; availableSeats; minPrice?; maxPrice? }

type TheatreDto = { id; name; description?; city; address; latitude?; longitude?; phone?; status;
                    ownerName?; screenCount; convenienceFeePerTicket; convenienceFeePct; taxPct;
                    cancellationCutoffMinutes; cancellationFeePct }

type ScreenDto = { id; name; rowLabels: string[]; rowTypes: string[]; seatsPerRow; aisleAfterSeat?; seatCount }
```

---

## 3. Live seat map — public

```
GET /api/shows/{id}/seats
```

```ts
type SeatMapResponse = {
  showId; movieId; movieTitle; moviePosterUrl?; startTime; endTime;
  screenId; screenName; theatreId; theatreName; city; address; aisleAfterSeat?;
  rows: { rowLabel: string; seats: SeatMapSeat[] }[];
  totalSeats: number; availableSeats: number; lockedSeats: number; bookedSeats: number;
  minPrice?; maxPrice?; serverTime: string  // ISO instant, use to offset the countdown
}

type SeatMapSeat = {
  showSeatId; seatId; label: "H-07"; rowLabel: "H"; seatNumber: 7;
  seatType: "STANDARD"|"PREMIUM"|"RECLINER"; price: string;
  status: "AVAILABLE"|"LOCKED"|"BOOKED"|"BLOCKED";
  secondsUntilFree: number | null   // only when LOCKED — countdown for the UI
}
```

> Rows come back in screen order, seats in seat-number order, with the aisle gap marked by
> `aisleAfterSeat`.

---

## 4. Seat locking — public (works signed out)

| Method | Path | Body | Returns |
|---|---|---|---|
| POST | `/api/locks` | `{showId, seatIds: number[], lockToken?}` | `LockResponse` |
| GET | `/api/locks/{token}` | | `{lockToken, showId, expiresAt, secondsRemaining}` |
| DELETE | `/api/locks/{token}` | | `{released: number}` |

```ts
type LockResponse = {
  lockToken: string; expiresAt: string; secondsRemaining: number;
  seats: SeatMapSeat[];                                  // seats you now hold
  rejected: { seatId; label; reason: "Already booked"|"Not available"|"Held by another user" }[]
}
```

- Re-POST with the same `lockToken` to **renew** the countdown.
- Partial success is normal: accepted seats come back in `seats`, contested ones in `rejected`.
- Default hold: **300 s**.

---

## 5. Pricing — public

```
POST /api/pricing/quote        { showId, seatIds: number[] }
```

```ts
type QuoteResponse = {
  showId; theatreId; theatreName; currency: "INR"; seatCount;
  seats: { seatId; label; seatType; price }[];
  ticketSubtotal: string;
  convenienceFeeNote: string;   // "₹25 x 3 tickets"
  convenienceFee: string;
  taxes: { label: "CGST @9%"; amount: string }[];   // two lines
  taxTotal: string;
  total: string;
  cancellationNote: string;
  holdNote: string;
}
```

---

## 6. Booking — requires auth

| Method | Path | Body | Notes |
|---|---|---|---|
| POST | `/api/bookings` | `{showId, seatIds, lockToken}` | `201`, send `Idempotency-Key` header |
| GET | `/api/bookings` | | caller's bookings, newest first |
| GET | `/api/bookings/{ref}` | | `BookingDetailDto` |
| POST | `/api/bookings/{ref}/pay` | `{method: "CARD"\|"UPI"\|"WALLET"\|"RAZORPAY", outcome?, razorpayOrderId?, razorpayPaymentId?, razorpaySignature?}` | idempotent |
| POST | `/api/bookings/{ref}/razorpay-order` | | `RazorpayOrderDto`; owner only, hold must be live |
| GET | `/api/bookings/{ref}/cancellation-quote` | | no side effects |
| POST | `/api/bookings/{ref}/cancel` | `{reason?}` | `CancelResponse` |

**Payments — public**

| Method | Path | Returns |
|---|---|---|
| GET | `/api/payments/config` | `{razorpayConfigured: boolean, razorpayKeyId: string\|null}` |

```ts
type RazorpayOrderDto = { orderId: string; amountPaise: number; currency: "INR"; keyId: string }
```

**Razorpay flow (when `razorpayConfigured=true`)**

1. `POST /api/bookings/{ref}/razorpay-order` → order priced server-side from the booking
2. open [Razorpay Checkout](https://checkout.razorpay.com/v1/checkout.js) with `{key, order_id, amount, currency}`
3. Checkout handler returns `{razorpay_order_id, razorpay_payment_id, razorpay_signature}`
4. `POST /api/bookings/{ref}/pay` with `{method: "RAZORPAY", razorpayOrderId, razorpayPaymentId, razorpaySignature}`
   → the server re-verifies the HMAC signature **and** fetches the order from Razorpay to confirm
   receipt/amount/status before a single seat flips to `BOOKED`. Tampered responses are rejected with `400`.

When `razorpayConfigured=false`, fall back to the demo gateway: `pay` with
`{method: "UPI"|"CARD"|"WALLET", outcome: "SUCCESS"|"FAILURE"}` (no money moves).

```ts
type BookingDetailDto = {
  id; bookingRef: string;
  status: "PENDING_PAYMENT"|"CONFIRMED"|"CANCELLED"|"EXPIRED"|"PAYMENT_FAILED";
  showId; showStartTime; showEndTime; movieTitle; moviePosterUrl?;
  theatreId; theatreName; city; address; screenName;
  seatsCount;
  seats: { seatId; label; seatType; price }[];
  ticketSubtotal; convenienceFee; taxAmount;
  taxBreakdown: { label; amount }[];
  totalAmount; refundAmount;
  holdExpiresAt; secondsUntilHoldExpires: number;   // 0 unless PENDING_PAYMENT
  createdAt; confirmedAt?; cancelledAt?;
  tickets: { ticketCode; seatLabel; seatType; price; status; qrDataUrl? }[];
  refund?: { amount; feeDeducted; taxRefunded; status; reason?; createdAt; processedAt? };
}

type CancellationQuoteDto = {
  eligible: boolean; reason?: string;
  bookingRef; status; showStartTime; minutesUntilShow; cutoffMinutes;
  paidAmount; cancellationCharge; taxRefunded; refundAmount;
  taxBreakdown: { label; amount }[]; policyNote: string;
}

type CancelResponse = { booking: BookingDetailDto; refund: RefundDto; message: string }
```

**Flow the UI should implement**

1. `GET /api/shows/{id}/seats` → render map
2. user picks seats → `POST /api/locks` (renew on a timer, ~ every 60 s while on the page)
3. `POST /api/pricing/quote` → show the full breakdown
4. login/register if needed
5. `POST /api/bookings` with `Idempotency-Key` → `PENDING_PAYMENT`
6. `POST /api/bookings/{ref}/pay` → `CONFIRMED`, `tickets[]` now populated with `qrDataUrl`
   (Razorpay: create the order first — see §6 — and pass the handler's signature triple)
7. on navigating away / "clear selection" → `DELETE /api/locks/{token}`

**Error codes you should handle**

| Status | Meaning | UI action |
|---|---|---|
| 401 | not signed in | redirect to login, keep the seat hold alive |
| 409 | seat taken / hold expired | refresh seat map, drop contested seats |
| 400 | validation / show started | show `message` |

---

## 7. Tickets — public (long unguessable code)

| Method | Path | Returns |
|---|---|---|
| GET | `/api/tickets/{code}` | `{ticketCode, payload}` |
| GET | `/api/tickets/{code}/image` | `image/png` |

---

## 8. Owner — requires `ROLE_OWNER` or `ROLE_ADMIN`

| Method | Path | Body |
|---|---|---|
| GET | `/api/owner/theatres` | |
| POST | `/api/owner/theatres` | `{name, description?, city, address, latitude?, longitude?, phone?}` |
| PUT | `/api/owner/theatres/{id}` | partial fields (+ `status` for admins) |
| PUT | `/api/owner/theatres/{id}/policy` | `{convenienceFeePerTicket?, convenienceFeePct?, taxPct?, cancellationCutoffMinutes?, cancellationFeePct?}` |
| GET | `/api/owner/theatres/{id}/screens` | |
| POST | `/api/owner/theatres/{id}/screens` | `{name, rowLabels: ["A","B"], rowTypes: ["RECLINER","STANDARD"], seatsPerRow, aisleAfterSeat?}` |
| GET | `/api/owner/shows?theatreId=&date=` | |
| POST | `/api/owner/shows` | `{movieId, screenId, startTime: ISO, basePrice}` |
| POST | `/api/owner/shows/{id}/cancel` | |
| GET | `/api/owner/theatres/{id}/bookings` | sales list |

`rowTypes` may be a single element (applies to all rows) or one per row.

---

## 9. Admin — requires `ROLE_ADMIN`

| Method | Path |
|---|---|
| GET | `/api/admin/theatres/pending` |
| POST | `/api/admin/theatres/{id}/approve` |
| POST | `/api/admin/theatres/{id}/reject` |
| GET | `/api/admin/movies` |
| POST | `/api/admin/movies` |
| PUT | `/api/admin/movies/{id}` |

---

## 10. Real-time (WebSocket / STOMP)

- Connect: `new SockJS("http://localhost:8080/ws")`, then STOMP over it.
- Subscribe: `/topic/shows/{showId}/seats`

```ts
type SeatEvent = {
  type: "SEAT_UPDATE" | "AVAILABILITY_COUNT";
  action?: "LOCK" | "UNLOCK" | "BOOK" | "CANCEL" | "EXPIRED" | "UPDATE";
  showId: number;
  seats?: { showSeatId; seatId; label; status; price }[];
  available?: number;
  at: string;
}
```

Use the push to patch the local seat map; fall back to `GET /api/shows/{id}/seats` polling
every 5 s if the socket drops.
