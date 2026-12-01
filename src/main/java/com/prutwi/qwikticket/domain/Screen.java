package com.prutwi.qwikticket.domain;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/**
 * A physical auditorium. Seats are generated from the row definition when the screen is
 * created, then reused for every show on that screen.
 */
@Entity
@Table(name = "screens",
        uniqueConstraints = @UniqueConstraint(name = "uq_screen_name", columnNames = {"theatre_id", "name"}))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Screen {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "theatre_id", nullable = false)
    private Theatre theatre;

    @Column(nullable = false, length = 80)
    private String name;

    /** Comma-separated row labels, e.g. {@code A,B,C,D,E,F}. */
    @Column(name = "row_labels", nullable = false, length = 100)
    private String rowLabels;

    /** Comma-separated seat type per row, e.g. {@code RECLINER,PREMIUM,PREMIUM,STANDARD,...}. */
    @Column(name = "row_types", nullable = false, length = 255)
    private String rowTypes;

    @Column(name = "seats_per_row", nullable = false)
    private Integer seatsPerRow;

    /** Draw a visual aisle gap in the seat map after this seat number. */
    @Column(name = "aisle_after_seat")
    private Integer aisleAfterSeat;

    @Column(name = "is_active", nullable = false)
    @Builder.Default
    private boolean active = true;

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

    public String[] rowLabelArray() {
        return rowLabels.split(",");
    }

    public String[] rowTypeArray() {
        return rowTypes.split(",");
    }
}
