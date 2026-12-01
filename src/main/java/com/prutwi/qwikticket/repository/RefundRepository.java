package com.prutwi.qwikticket.repository;

import com.prutwi.qwikticket.domain.Refund;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface RefundRepository extends JpaRepository<Refund, Long> {

    Optional<Refund> findFirstByBookingIdOrderByCreatedAtDesc(Long bookingId);
}
