package com.prutwi.qwikticket.controller;

import com.prutwi.qwikticket.dto.BookingDtos.PaymentConfigDto;
import com.prutwi.qwikticket.service.RazorpayService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Payment capability discovery, so checkout can render Razorpay when the keys
 * are present and fall back to the demo gateway when they are not.
 *
 * <p>The key id is public by design (Razorpay ships it to every browser); the
 * key secret never leaves the server.
 */
@RestController
@RequestMapping("/api/payments")
public class PaymentController {

    private final RazorpayService razorpayService;

    public PaymentController(RazorpayService razorpayService) {
        this.razorpayService = razorpayService;
    }

    @GetMapping("/config")
    public PaymentConfigDto config() {
        return new PaymentConfigDto(razorpayService.configured(), razorpayService.keyId());
    }
}
