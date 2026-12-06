package com.pctheone.money_flow.services.email;

//---- One transactional email. idempotencyKey makes a retry return the first result instead of sending twice.
public record EmailMessage(String to, String subject, String text, String html, String idempotencyKey) {
}
