package com.prutwi.qwikticket.domain;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * An independent cinema. Owners register their own theatres, which is what makes the
 * platform usable by small local halls and not just a single chain.
 *
 * <p>All pricing and cancellation policy lives here so every quote the customer sees
 * is derived from one configurable source of truth.
 */
@Entity
@Table(name = "theatres")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Theatre {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id", nullable = false)
    private User owner;

    @Column(nullable = false, length = 150)
    private String name;

    @Column(length = 500)
    private String description;

    @Column(nullable = false, length = 80)
    private String city;

    @Column(nullable = false, length = 255)
    private String address;

    private Double latitude;
    private Double longitude;

    @Column(length = 20)
    private String phone;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Builder.Default
    private TheatreStatus status = TheatreStatus.PENDING;

    // ---- pricing -----------------------------------------------------------

    /** Flat per-ticket convenience fee, shown as its own line item. */
    @Column(name = "convenience_fee_per_ticket", nullable = false, precision = 10, scale = 2)
    @Builder.Default
    private BigDecimal convenienceFeePerTicket = new BigDecimal("20.00");

    /** Optional percentage-based convenience fee (on top of the flat fee). */
    @Column(name = "convenience_fee_pct", nullable = false, precision = 5, scale = 2)
    @Builder.Default
    private BigDecimal convenienceFeePct = BigDecimal.ZERO;

    /** GST applied to (tickets + convenience fee). Split into CGST/SGST for display. */
    @Column(name = "tax_pct", nullable = false, precision = 5, scale = 2)
    @Builder.Default
    private BigDecimal taxPct = new BigDecimal("18.00");

    // ---- cancellation ------------------------------------------------------

    /** Minutes before showtime after which cancellation is no longer allowed. */
    @Column(name = "cancellation_cutoff_minutes", nullable = false)
    @Builder.Default
    private Integer cancellationCutoffMinutes = 120;

    /** Percentage withheld from the refund as a cancellation charge. */
    @Column(name = "cancellation_fee_pct", nullable = false, precision = 5, scale = 2)
    @Builder.Default
    private BigDecimal cancellationFeePct = new BigDecimal("10.00");

    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    @Builder.Default
    private Instant updatedAt = Instant.now();

    @PreUpdate
    void onUpdate() {
        this.updatedAt = Instant.now();
    }
}
