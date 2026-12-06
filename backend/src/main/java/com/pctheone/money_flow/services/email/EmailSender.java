package com.pctheone.money_flow.services.email;

//---- Transactional email delivery (password reset). Throws EmailDeliveryException when the provider refuses.
public interface EmailSender {

    void send(EmailMessage message);
}
