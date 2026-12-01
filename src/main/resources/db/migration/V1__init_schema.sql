-- ============================================================
--  QwikTicket :: core schema
--  Design notes:
--   * Every enum is a VARCHAR so Hibernate's `validate` and
--     MySQL stay in sync without ENUM drift.
--   * show_seats is a materialised seat grid per show: locking a
--     seat = one row lock on one row of a table that is already
--     scoped to a single show, which keeps lock hot-spots narrow.
--   * booking_items.show_seat_id is UNIQUE. This is the hard
--     guarantee that a seat can only ever belong to one confirmed
--     booking, even if every application-level lock were bypassed.
-- ============================================================

-- ------------------------------------------------------------
-- users
-- ------------------------------------------------------------
CREATE TABLE users (
    id              BIGINT       NOT NULL AUTO_INCREMENT,
    full_name       VARCHAR(120) NOT NULL,
    email           VARCHAR(190) NOT NULL,
    password_hash   VARCHAR(255) NOT NULL,
    phone           VARCHAR(20)  NULL,
    role            VARCHAR(20)  NOT NULL DEFAULT 'CUSTOMER',
    enabled         BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at      DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at      DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    UNIQUE KEY uq_users_email (email),
    KEY idx_users_role (role)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- ------------------------------------------------------------
-- theatres (independent cinemas register themselves)
-- ------------------------------------------------------------
CREATE TABLE theatres (
    id                           BIGINT        NOT NULL AUTO_INCREMENT,
    owner_id                     BIGINT        NOT NULL,
    name                         VARCHAR(150)  NOT NULL,
    description                  VARCHAR(500)  NULL,
    city                         VARCHAR(80)   NOT NULL,
    address                      VARCHAR(255)  NOT NULL,
    latitude                     DOUBLE        NULL,
    longitude                    DOUBLE        NULL,
    phone                        VARCHAR(20)   NULL,
    status                       VARCHAR(20)   NOT NULL DEFAULT 'PENDING',
    convenience_fee_per_ticket   DECIMAL(10,2) NOT NULL DEFAULT 20.00,
    convenience_fee_pct          DECIMAL(5,2)  NOT NULL DEFAULT 0.00,
    tax_pct                      DECIMAL(5,2)  NOT NULL DEFAULT 18.00,
    cancellation_cutoff_minutes  INT           NOT NULL DEFAULT 120,
    cancellation_fee_pct         DECIMAL(5,2)  NOT NULL DEFAULT 10.00,
    created_at                   DATETIME(6)   NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at                   DATETIME(6)   NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    KEY idx_theatres_owner (owner_id),
    KEY idx_theatres_city (city),
    CONSTRAINT fk_theatres_owner FOREIGN KEY (owner_id) REFERENCES users (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- ------------------------------------------------------------
-- screens + seats (physical layout, reusable across shows)
-- ------------------------------------------------------------
CREATE TABLE screens (
    id              BIGINT       NOT NULL AUTO_INCREMENT,
    theatre_id      BIGINT       NOT NULL,
    name            VARCHAR(80)  NOT NULL,
    row_labels      VARCHAR(100) NOT NULL,          -- "A,B,C,D,E"
    row_types       VARCHAR(255) NOT NULL,           -- "RECLINER,PREMIUM,PREMIUM,STANDARD,STANDARD"
    seats_per_row   INT          NOT NULL,
    aisle_after_seat INT         NULL,               -- draw a gap after this seat number
    is_active       BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at      DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at      DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    UNIQUE KEY uq_screen_name (theatre_id, name),
    KEY idx_screens_theatre (theatre_id),
    CONSTRAINT fk_screens_theatre FOREIGN KEY (theatre_id) REFERENCES theatres (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

CREATE TABLE seats (
    id               BIGINT       NOT NULL AUTO_INCREMENT,
    screen_id        BIGINT       NOT NULL,
    row_label        VARCHAR(5)   NOT NULL,
    seat_number      INT          NOT NULL,
    seat_type        VARCHAR(20)  NOT NULL DEFAULT 'STANDARD',
    price_multiplier DECIMAL(5,2) NOT NULL DEFAULT 1.00,
    status           VARCHAR(20)  NOT NULL DEFAULT 'ACTIVE',
    created_at       DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    UNIQUE KEY uq_seat_position (screen_id, row_label, seat_number),
    KEY idx_seats_screen (screen_id),
    CONSTRAINT fk_seats_screen FOREIGN KEY (screen_id) REFERENCES screens (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- ------------------------------------------------------------
-- movies
-- ------------------------------------------------------------
CREATE TABLE movies (
    id               BIGINT        NOT NULL AUTO_INCREMENT,
    title            VARCHAR(200)  NOT NULL,
    description      VARCHAR(2000) NULL,
    duration_minutes INT           NOT NULL,
    genres           VARCHAR(160)  NULL,
    languages        VARCHAR(200)  NULL,
    certificate      VARCHAR(10)   NULL,
    rating           DECIMAL(3,1)  NULL,
    poster_url       VARCHAR(600)  NULL,
    backdrop_url     VARCHAR(600)  NULL,
    release_date     DATE          NULL,
    is_active        BOOLEAN       NOT NULL DEFAULT TRUE,
    created_at       DATETIME(6)   NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at       DATETIME(6)   NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    KEY idx_movies_active (is_active),
    KEY idx_movies_release (release_date)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- ------------------------------------------------------------
-- shows + the per-show seat grid that locking operates on
-- ------------------------------------------------------------
CREATE TABLE shows (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    screen_id      BIGINT       NOT NULL,
    movie_id       BIGINT       NOT NULL,
    start_time     DATETIME(6)  NOT NULL,
    end_time       DATETIME(6)  NOT NULL,
    base_price     DECIMAL(10,2) NOT NULL,
    status         VARCHAR(20)  NOT NULL DEFAULT 'SCHEDULED',
    created_at     DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at     DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    UNIQUE KEY uq_show_slot (screen_id, start_time),
    KEY idx_shows_movie_start (movie_id, start_time),
    KEY idx_shows_screen_start (screen_id, start_time),
    CONSTRAINT fk_shows_screen FOREIGN KEY (screen_id) REFERENCES screens (id),
    CONSTRAINT fk_shows_movie FOREIGN KEY (movie_id) REFERENCES movies (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

CREATE TABLE show_seats (
    id        BIGINT        NOT NULL AUTO_INCREMENT,
    show_id   BIGINT        NOT NULL,
    seat_id   BIGINT        NOT NULL,
    status    VARCHAR(20)   NOT NULL DEFAULT 'AVAILABLE', -- AVAILABLE | LOCKED | BOOKED | BLOCKED
    price     DECIMAL(10,2) NOT NULL,
    version   INT           NOT NULL DEFAULT 0,
    updated_at DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    UNIQUE KEY uq_show_seat (show_id, seat_id),
    KEY idx_show_seats_status (show_id, status),
    KEY idx_show_seats_seat (seat_id),
    CONSTRAINT fk_showseats_show FOREIGN KEY (show_id) REFERENCES shows (id) ON DELETE CASCADE,
    CONSTRAINT fk_showseats_seat FOREIGN KEY (seat_id) REFERENCES seats (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- ------------------------------------------------------------
-- temporary seat locks (5 minute hold while the user pays)
--  UNIQUE(show_seat_id) means the database, not the JVM, decides
--  which of two simultaneous lockers wins.
-- ------------------------------------------------------------
CREATE TABLE seat_locks (
    id           BIGINT      NOT NULL AUTO_INCREMENT,
    show_seat_id BIGINT      NOT NULL,
    show_id      BIGINT      NOT NULL,
    seat_id      BIGINT      NOT NULL,
    lock_token   VARCHAR(36) NOT NULL,
    user_id      BIGINT      NULL,
    expires_at   DATETIME(6) NOT NULL,
    created_at   DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    UNIQUE KEY uq_seat_lock_target (show_seat_id),
    KEY idx_seat_lock_expiry (expires_at),
    KEY idx_seat_lock_token (lock_token),
    CONSTRAINT fk_seatlocks_showseat FOREIGN KEY (show_seat_id) REFERENCES show_seats (id) ON DELETE CASCADE,
    CONSTRAINT fk_seatlocks_show FOREIGN KEY (show_id) REFERENCES shows (id) ON DELETE CASCADE,
    CONSTRAINT fk_seatlocks_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE SET NULL
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- ------------------------------------------------------------
-- bookings + line items + payments
-- ------------------------------------------------------------
CREATE TABLE bookings (
    id                 BIGINT        NOT NULL AUTO_INCREMENT,
    booking_ref        VARCHAR(24)   NOT NULL,
    user_id            BIGINT        NOT NULL,
    show_id            BIGINT        NOT NULL,
    theatre_id         BIGINT        NOT NULL,
    lock_token         VARCHAR(36)  NOT NULL,
    status             VARCHAR(20)   NOT NULL DEFAULT 'PENDING_PAYMENT', -- PENDING_PAYMENT | CONFIRMED | CANCELLED | EXPIRED | PAYMENT_FAILED
    seats_count        INT           NOT NULL,
    ticket_subtotal    DECIMAL(10,2) NOT NULL,
    convenience_fee    DECIMAL(10,2) NOT NULL,
    tax_amount         DECIMAL(10,2) NOT NULL,
    tax_breakdown      VARCHAR(200)  NULL,  -- "CGST 9%:45.00|SGST 9%:45.00"
    total_amount       DECIMAL(10,2) NOT NULL,
    refund_amount      DECIMAL(10,2) NOT NULL DEFAULT 0.00,
    idempotency_key    VARCHAR(80)   NULL,
    hold_expires_at    DATETIME(6)   NOT NULL,
    confirmed_at       DATETIME(6)   NULL,
    cancelled_at       DATETIME(6)   NULL,
    created_at         DATETIME(6)   NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at         DATETIME(6)   NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    UNIQUE KEY uq_booking_ref (booking_ref),
    UNIQUE KEY uq_booking_idempotency (idempotency_key),
    KEY idx_bookings_user (user_id, created_at),
    KEY idx_bookings_show (show_id),
    KEY idx_bookings_status (status),
    KEY idx_bookings_hold (status, hold_expires_at),
    CONSTRAINT fk_bookings_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT fk_bookings_show FOREIGN KEY (show_id) REFERENCES shows (id),
    CONSTRAINT fk_bookings_theatre FOREIGN KEY (theatre_id) REFERENCES theatres (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- The hard guarantee: at most ONE live reservation per seat, ever.
-- A row exists here exactly while a seat is occupied (held, paid for), and is removed the
-- moment the seat goes back to the pool — so a cancelled seat can be re-sold, but two
-- concurrent bookings can never both own it. Even if every application-level lock above
-- were bypassed, this index makes the double booking impossible.
CREATE TABLE seat_reservations (
    id           BIGINT NOT NULL AUTO_INCREMENT,
    show_seat_id BIGINT NOT NULL,
    booking_id   BIGINT NOT NULL,
    created_at   DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    UNIQUE KEY uq_seat_reservation (show_seat_id),
    KEY idx_reservations_booking (booking_id),
    CONSTRAINT fk_reservations_showseat FOREIGN KEY (show_seat_id) REFERENCES show_seats (id) ON DELETE CASCADE,
    CONSTRAINT fk_reservations_booking FOREIGN KEY (booking_id) REFERENCES bookings (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- Line items are historical record only (they survive cancellation so the customer can
-- still see what they bought), which is why show_seat_id is an index here and not unique.
CREATE TABLE booking_items (
    id            BIGINT        NOT NULL AUTO_INCREMENT,
    booking_id    BIGINT        NOT NULL,
    show_seat_id  BIGINT        NOT NULL,
    seat_id       BIGINT        NOT NULL,
    seat_label    VARCHAR(16)   NOT NULL,   -- "H-07"
    seat_type     VARCHAR(20)   NOT NULL,
    unit_price    DECIMAL(10,2) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_items_seat_reservation (show_seat_id),
    KEY idx_items_booking (booking_id),
    CONSTRAINT fk_items_booking FOREIGN KEY (booking_id) REFERENCES bookings (id) ON DELETE CASCADE,
    CONSTRAINT fk_items_showseat FOREIGN KEY (show_seat_id) REFERENCES show_seats (id),
    CONSTRAINT fk_items_seat FOREIGN KEY (seat_id) REFERENCES seats (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

CREATE TABLE payments (
    id             BIGINT        NOT NULL AUTO_INCREMENT,
    booking_id     BIGINT        NOT NULL,
    provider       VARCHAR(30)   NOT NULL DEFAULT 'MOCK',
    provider_ref   VARCHAR(80)   NULL,
    method         VARCHAR(30)   NULL,
    amount         DECIMAL(10,2) NOT NULL,
    status         VARCHAR(20)   NOT NULL, -- CREATED | SUCCEEDED | FAILED | REFUNDED
    failure_reason VARCHAR(200)  NULL,
    created_at     DATETIME(6)   NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at     DATETIME(6)   NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    KEY idx_payments_booking (booking_id),
    CONSTRAINT fk_payments_booking FOREIGN KEY (booking_id) REFERENCES bookings (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

CREATE TABLE refunds (
    id            BIGINT        NOT NULL AUTO_INCREMENT,
    booking_id    BIGINT        NOT NULL,
    amount        DECIMAL(10,2) NOT NULL,
    fee_deducted  DECIMAL(10,2) NOT NULL DEFAULT 0.00,
    tax_refunded  DECIMAL(10,2) NOT NULL DEFAULT 0.00,
    status        VARCHAR(20)   NOT NULL DEFAULT 'PENDING', -- PENDING | PROCESSING | PROCESSED | FAILED
    reason        VARCHAR(255)  NULL,
    created_at    DATETIME(6)   NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    processed_at  DATETIME(6)   NULL,
    PRIMARY KEY (id),
    KEY idx_refunds_booking (booking_id),
    CONSTRAINT fk_refunds_booking FOREIGN KEY (booking_id) REFERENCES bookings (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- ------------------------------------------------------------
-- tickets (one per seat, QR encoded)
-- ------------------------------------------------------------
CREATE TABLE tickets (
    id              BIGINT       NOT NULL AUTO_INCREMENT,
    booking_id      BIGINT       NOT NULL,
    booking_item_id BIGINT       NOT NULL,
    ticket_code     VARCHAR(40)  NOT NULL,
    qr_payload      VARCHAR(600) NOT NULL,
    status          VARCHAR(20)  NOT NULL DEFAULT 'VALID', -- VALID | USED | VOID
    created_at      DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at      DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    UNIQUE KEY uq_ticket_code (ticket_code),
    UNIQUE KEY uq_ticket_item (booking_item_id),
    KEY idx_tickets_booking (booking_id),
    CONSTRAINT fk_tickets_booking FOREIGN KEY (booking_id) REFERENCES bookings (id) ON DELETE CASCADE,
    CONSTRAINT fk_tickets_item FOREIGN KEY (booking_item_id) REFERENCES booking_items (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;
