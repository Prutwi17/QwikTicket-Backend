package com.prutwi.qwikticket.service;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import com.prutwi.qwikticket.domain.*;
import com.prutwi.qwikticket.dto.BookingDtos.TicketDto;
import com.prutwi.qwikticket.repository.BookingItemRepository;
import com.prutwi.qwikticket.repository.TicketRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.util.Base64;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Issue and render tickets.
 *
 * <p>Every seat gets its own ticket with its own QR code, so a group can arrive separately
 * and each person scans in independently — and a partially-used booking is representable.
 */
@Service
public class TicketService {

    private static final int QR_SIZE = 320;

    private final TicketRepository ticketRepository;
    private final BookingItemRepository bookingItemRepository;

    public TicketService(TicketRepository ticketRepository, BookingItemRepository bookingItemRepository) {
        this.ticketRepository = ticketRepository;
        this.bookingItemRepository = bookingItemRepository;
    }

    /** Creates one ticket per seat of a confirmed booking. Safe to call twice — it is a no-op for seats that already have a ticket. */
    @Transactional
    public List<Ticket> issueFor(Booking booking) {
        List<Ticket> issued = new java.util.ArrayList<>();
        for (BookingItem item : booking.getItems()) {
            if (ticketRepository.existsByBookingItemId(item.getId())) {
                continue;
            }
            String code = "QWT-" + booking.getBookingRef() + "-" + (issued.size() + 1);
            String payload = String.join("|",
                    "QWT1",
                    code,
                    booking.getBookingRef(),
                    String.valueOf(booking.getShow().getId()),
                    item.getSeatLabel(),
                    item.getUnitPrice().toPlainString());

            issued.add(ticketRepository.save(Ticket.builder()
                    .booking(booking)
                    .bookingItem(item)
                    .ticketCode(code)
                    .qrPayload(payload)
                    .status(TicketStatus.VALID)
                    .build()));
        }
        return issued;
    }

    @Transactional(readOnly = true)
    public List<TicketDto> dtosFor(Long bookingId) {
        return ticketRepository.findByBookingWithItems(bookingId).stream()
                .map(t -> new TicketDto(
                        t.getTicketCode(),
                        t.getBookingItem().getSeatLabel(),
                        t.getBookingItem().getSeatType().name(),
                        t.getBookingItem().getUnitPrice(),
                        t.getStatus().name(),
                        renderDataUrl(t.getQrPayload())))
                .toList();
    }

    @Transactional
    public void voidFor(Long bookingId) {
        for (Ticket ticket : ticketRepository.findByBookingWithItems(bookingId)) {
            ticket.setStatus(TicketStatus.VOID);
            ticketRepository.save(ticket);
        }
    }

    /** Renders the payload as an inline PNG so the client just sets it on an {@code <img>}. */
    public String renderDataUrl(String payload) {
        try {
            Map<EncodeHintType, Object> hints = new EnumMap<>(EncodeHintType.class);
            hints.put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M);
            hints.put(EncodeHintType.MARGIN, 1);

            BitMatrix matrix = new QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, QR_SIZE, QR_SIZE, hints);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            MatrixToImageWriter.writeToStream(matrix, "PNG", out);
            return "data:image/png;base64," + Base64.getEncoder().encodeToString(out.toByteArray());
        } catch (Exception ex) {
            // A broken image must not take a confirmed booking down with it.
            return null;
        }
    }

    public String rawPayload(String ticketCode) {
        return ticketRepository.findByTicketCode(ticketCode)
                .map(Ticket::getQrPayload)
                .orElse(null);
    }
}
