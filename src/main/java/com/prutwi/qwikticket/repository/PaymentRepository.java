package com.prutwi.qwikticket.repository;

import com.prutwi.qwikticket.domain.Payment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface PaymentRepository extends JpaRepository<Payment, Long> {

    List<Payment> findByBookingIdOrderByCreatedAtDesc(Long bookingId);

    Optional<Payment> findFirstByBookingIdAndStatus(Long bookingId,
                                                    com.prutwi.qwikticket.domain.PaymentStatus status);
}
