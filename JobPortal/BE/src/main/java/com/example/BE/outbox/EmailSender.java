package com.example.BE.outbox;

// Hợp đồng gửi email thông báo cho OutboxRelayWorker (tách riêng để dễ fallback NoOp hoặc mock trong test).
public interface EmailSender {

    void send(EmailMessage message);

    record EmailMessage(
            Long eventId,
            String eventType,
            String toEmail,
            String toName,
            String subject,
            String textContent
    ) {
        // Che email người nhận và nội dung để AOP logging không ghi dữ liệu cá nhân ra log.
        @Override
        public String toString() {
            return "EmailMessage[eventId=" + eventId + ", eventType=" + eventType + "]";
        }
    }
}
