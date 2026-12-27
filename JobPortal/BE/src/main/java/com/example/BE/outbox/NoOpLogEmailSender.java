package com.example.BE.outbox;

import lombok.extern.slf4j.Slf4j;

// Fallback khi thiếu BREVO_API_KEY hoặc BREVO_SENDER_EMAIL để môi trường local/CI vẫn chạy trọn luồng outbox.
@Slf4j
public class NoOpLogEmailSender implements EmailSender {

    @Override
    public void send(EmailMessage message) {
        log.info(
                "NoOpLogEmailSender: bo qua gui email that (chua cau hinh BREVO_API_KEY) cho outbox eventId={}, eventType={}",
                message.eventId(), message.eventType());
    }
}
