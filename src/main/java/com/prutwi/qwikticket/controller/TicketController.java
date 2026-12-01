package com.prutwi.qwikticket.controller;

import com.prutwi.qwikticket.common.NotFoundException;
import com.prutwi.qwikticket.service.TicketService;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Ticket retrieval.
 *
 * <p>The ticket code is a long, unguessable string, so the QR can be fetched without a
 * session — which is what lets a ticket be opened on a second device at the door.
 */
@RestController
@RequestMapping("/api/tickets")
public class TicketController {

    private final TicketService ticketService;

    public TicketController(TicketService ticketService) {
        this.ticketService = ticketService;
    }

    /** The raw QR payload, for clients that want to render their own code. */
    @GetMapping("/{code}")
    public Map<String, String> payload(@PathVariable String code) {
        String payload = ticketService.rawPayload(code);
        if (payload == null) {
            throw new NotFoundException("No ticket with that code.");
        }
        return Map.of("ticketCode", code, "payload", payload);
    }

    /** The QR image itself, as a PNG. */
    @GetMapping(value = "/{code}/image", produces = MediaType.IMAGE_PNG_VALUE)
    public ResponseEntity<byte[]> image(@PathVariable String code) {
        String payload = ticketService.rawPayload(code);
        if (payload == null) {
            throw new NotFoundException("No ticket with that code.");
        }
        String dataUrl = ticketService.renderDataUrl(payload);
        if (dataUrl == null) {
            throw new NotFoundException("Could not render that ticket.");
        }
        byte[] png = java.util.Base64.getDecoder().decode(dataUrl.substring(dataUrl.indexOf(',') + 1));
        return ResponseEntity.ok().contentType(MediaType.IMAGE_PNG).body(png);
    }
}
