package com.prutwi.qwikticket.service;

import com.prutwi.qwikticket.common.AppException;
import com.prutwi.qwikticket.config.AppProperties;
import com.prutwi.qwikticket.domain.Booking;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;

/**
 * Thin client for the Razorpay Orders API + checkout signature verification.
 *
 * <p>Flow: the browser asks us to create an order for a pending booking, opens
 * Razorpay Checkout with that order id, and on success posts the
 * {@code order_id | payment_id} signature back. We recompute the HMAC with our
 * key secret and only confirm the booking when it matches — the client can
 * never assert "I paid" on its own.
 *
 * <p>With no keys configured ({@code RAZORPAY_KEY_ID}/{@code RAZORPAY_KEY_SECRET})
 * every method reports {@link #configured()} = false and callers fall back to
 * the demo gateway.
 */
@Service
public class RazorpayService {

    private static final Logger log = LoggerFactory.getLogger(RazorpayService.class);
    private static final String ORDERS_URL = "https://api.razorpay.com/v1/orders";

    private final AppProperties props;
    private final RestClient rest;

    public RazorpayService(AppProperties props) {
        this.props = props;
        this.rest = RestClient.builder()
                .baseUrl("https://api.razorpay.com")
                .defaultHeader("Authorization", basicAuth(props.razorpay().keyId(), props.razorpay().keySecret()))
                .build();
    }

    public boolean configured() {
        return props.razorpay().configured();
    }

    /** The publishable key the Checkout widget needs. Null when unconfigured. */
    public String keyId() {
        return configured() ? props.razorpay().keyId() : null;
    }

    /**
     * Creates a Razorpay order for the booking's exact total, so the amount the
     * customer sees in the modal is decided server-side.
     *
     * @return the Razorpay order id ({@code order_...})
     */
    public String createOrder(Booking booking) {
        if (!configured()) {
            throw new AppException(503, "Razorpay keys are not configured on this server.");
        }
        int paise = booking.getTotalAmount().movePointRight(2).intValueExact();
        try {
            Map<?, ?> response = rest.post()
                    .uri("/v1/orders")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of(
                            "amount", paise,
                            "currency", "INR",
                            "receipt", booking.getBookingRef(),
                            "partial_payment", false))
                    .retrieve()
                    .body(Map.class);
            String orderId = response == null ? null : (String) response.get("id");
            if (orderId == null || orderId.isBlank()) {
                throw new AppException(502, "Razorpay did not return an order id.");
            }
            return orderId;
        } catch (AppException ex) {
            throw ex;
        } catch (Exception ex) {
            log.error("Razorpay order creation failed for {}", booking.getBookingRef(), ex);
            throw new AppException(502, "Could not reach Razorpay to start the payment. Please try again.");
        }
    }

    /**
     * Verifies the Checkout handler's response: the HMAC signature over
     * {@code order_id|payment_id}, plus the order itself (it must be Razorpay's,
     * for this booking's reference, this amount, and now paid).
     */
    public void verifyPayment(Booking booking, String orderId, String paymentId, String signature) {
        if (!configured()) {
            throw new AppException(503, "Razorpay keys are not configured on this server.");
        }
        if (orderId == null || paymentId == null || signature == null) {
            throw new AppException(400, "The Razorpay response was incomplete. Please try paying again.");
        }

        String expected = hmacHex(orderId + "|" + paymentId, props.razorpay().keySecret());
        if (!MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                signature.getBytes(StandardCharsets.UTF_8))) {
            log.warn("Razorpay signature mismatch for {}", booking.getBookingRef());
            throw new AppException(400, "Payment could not be verified with Razorpay. Please try again.");
        }

        // The signature proves Razorpay issued it; the order proves it was ours.
        Map<?, ?> order = rest.get()
                .uri("/v1/orders/{id}", orderId)
                .retrieve()
                .body(Map.class);
        if (order == null) {
            throw new AppException(502, "Could not confirm the payment with Razorpay.");
        }
        String receipt = (String) order.get("receipt");
        Number amount = (Number) order.get("amount");
        String status = (String) order.get("status");
        int expectedPaise = booking.getTotalAmount().movePointRight(2).intValueExact();

        boolean ours = booking.getBookingRef().equals(receipt);
        boolean rightAmount = amount != null && amount.intValue() == expectedPaise;
        boolean paid = "paid".equalsIgnoreCase(status);
        if (!ours || !rightAmount || !paid) {
            log.warn("Razorpay order check failed for {}: receipt={}, amount={}, status={}",
                    booking.getBookingRef(), receipt, amount, status);
            throw new AppException(400, "That Razorpay payment does not match this booking.");
        }
    }

    private static String hmacHex(String data, String secret) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new IllegalStateException("HMAC-SHA256 unavailable", ex);
        }
    }

    private static String basicAuth(String keyId, String keySecret) {
        String id = keyId == null ? "" : keyId;
        String secret = keySecret == null ? "" : keySecret;
        return "Basic " + Base64.getEncoder()
                .encodeToString((id + ":" + secret).getBytes(StandardCharsets.UTF_8));
    }
}
