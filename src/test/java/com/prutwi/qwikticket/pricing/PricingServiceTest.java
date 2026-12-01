package com.prutwi.qwikticket.pricing;

import com.prutwi.qwikticket.domain.Theatre;
import com.prutwi.qwikticket.service.PricingService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pricing is pure arithmetic with no I/O, so it is tested without a Spring context.
 *
 * <p>These numbers are the contract the customer sees: ticket subtotal, convenience fee,
 * GST split in half, and the refund calculation that mirrors them.
 */
class PricingServiceTest {

    private final PricingService pricing = new PricingService(null, null, null);

    private Theatre theatre(BigDecimal feePerTicket, BigDecimal feePct, BigDecimal taxPct,
                            BigDecimal cancellationFeePct) {
        return Theatre.builder()
                .convenienceFeePerTicket(feePerTicket)
                .convenienceFeePct(feePct)
                .taxPct(taxPct)
                .cancellationFeePct(cancellationFeePct)
                .cancellationCutoffMinutes(120)
                .build();
    }

    @Test
    @DisplayName("3 x ₹250 tickets with ₹20 fee and 18% GST")
    void breakdownIsItemisedAndConsistent() {
        Theatre t = theatre(new BigDecimal("20.00"), BigDecimal.ZERO,
                new BigDecimal("18.00"), new BigDecimal("10.00"));

        PricingService.Breakdown b = pricing.compute(t,
                List.of(new BigDecimal("250.00"), new BigDecimal("250.00"), new BigDecimal("250.00")));

        assertEquals(new BigDecimal("750.00"), b.subtotal(), "ticket subtotal");
        assertEquals(new BigDecimal("60.00"), b.convenienceFee(), "₹20 x 3 tickets");
        assertEquals(new BigDecimal("810.00"),
                b.subtotal().add(b.convenienceFee()), "taxable value");
        assertEquals(new BigDecimal("145.80"), b.taxTotal(), "18% of ₹810");

        // The two statutory halves must add up to the total tax, to the paisa.
        BigDecimal halves = b.taxes().stream()
                .map(PricingDtosTaxLineAmount::get)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertEquals(b.taxTotal(), halves, "CGST + SGST must equal the tax total");

        assertEquals(new BigDecimal("955.80"), b.total(), "₹810 + ₹145.80");
        assertEquals(2, b.taxes().size(), "tax must be shown as two lines, not one lump sum");
    }

    @Test
    @DisplayName("Zero fees and zero tax still produce a clean total")
    void zeroFeeAndTax() {
        Theatre t = theatre(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);

        PricingService.Breakdown b = pricing.compute(t, List.of(new BigDecimal("499.00")));

        assertEquals(new BigDecimal("499.00"), b.subtotal());
        assertEquals(0, b.convenienceFee().signum(), "no fee configured");
        assertEquals(0, b.taxTotal().signum(), "no tax configured");
        assertEquals(new BigDecimal("499.00"), b.total());
        assertTrue(b.taxes().stream().allMatch(tax -> tax.amount().signum() == 0));
    }

    @Test
    @DisplayName("Percentage convenience fee is charged on the ticket value")
    void percentageFeeIsAppliedToSubtotal() {
        Theatre t = theatre(BigDecimal.ZERO, new BigDecimal("5.00"),
                new BigDecimal("18.00"), BigDecimal.ZERO);

        PricingService.Breakdown b = pricing.compute(t, List.of(new BigDecimal("1000.00")));

        assertEquals(new BigDecimal("50.00"), b.convenienceFee(), "5% of ₹1000");
        assertEquals(new BigDecimal("189.00"), b.taxTotal(), "18% of ₹1050");
    }

    @Test
    @DisplayName("Cancellation returns tickets+fee minus the charge, plus proportional tax")
    void refundMirrorsTheOriginalCharge() {
        Theatre t = theatre(new BigDecimal("20.00"), BigDecimal.ZERO,
                new BigDecimal("18.00"), new BigDecimal("10.00"));

        PricingService.Breakdown paid = pricing.compute(t,
                List.of(new BigDecimal("250.00"), new BigDecimal("250.00"), new BigDecimal("250.00")));
        PricingService.RefundBreakdown refund = pricing.refund(t, paid);

        // 10% of (₹750 tickets + ₹60 fee) = ₹81.00 kept
        assertEquals(new BigDecimal("81.00"), refund.cancellationCharge());
        // 10% of the ₹145.80 tax is retained, the rest comes back
        assertEquals(new BigDecimal("14.58"), paid.taxTotal().subtract(refund.taxRefunded()),
                "tax retained must be proportional to the charge");
        assertEquals(new BigDecimal("131.22"), refund.taxRefunded());
        // ₹955.80 paid − ₹81.00 charge − ₹14.58 tax retained
        assertEquals(new BigDecimal("860.22"), refund.refundAmount());

        BigDecimal sum = refund.refundAmount()
                .add(refund.cancellationCharge())
                .add(paid.taxTotal().subtract(refund.taxRefunded()));
        assertEquals(paid.total(), sum, "refund + charge + retained tax must equal what was paid");
    }

    @Test
    @DisplayName("A 100% cancellation fee returns nothing")
    void fullFeeMeansNoRefund() {
        Theatre t = theatre(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                new BigDecimal("100.00"));

        PricingService.Breakdown paid = pricing.compute(t, List.of(new BigDecimal("300.00")));
        PricingService.RefundBreakdown refund = pricing.refund(t, paid);

        assertEquals(0, refund.refundAmount().signum(), "a full fee must return nothing");
        assertEquals(new BigDecimal("300.00"), refund.cancellationCharge());
    }

    /** Tiny accessor so the stream above reads clearly. */
    private static final class PricingDtosTaxLineAmount {
        private static BigDecimal get(com.prutwi.qwikticket.dto.PricingDtos.TaxLine line) {
            return line.amount();
        }
    }
}
