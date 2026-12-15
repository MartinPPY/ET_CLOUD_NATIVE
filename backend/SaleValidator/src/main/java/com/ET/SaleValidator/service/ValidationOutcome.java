package com.ET.SaleValidator.service;

import com.ET.SaleValidator.event.SaleRawDlqEvent;
import com.ET.SaleValidator.event.SaleRejectedEvent;
import com.ET.SaleValidator.event.SaleValidatedEvent;

public record ValidationOutcome(
        boolean valid,
        SaleValidatedEvent validatedEvent,
        SaleRawDlqEvent dlqEvent,
        SaleRejectedEvent rejectedEvent
) {

    public static ValidationOutcome accepted(SaleValidatedEvent validatedEvent) {
        return new ValidationOutcome(true, validatedEvent, null, null);
    }

    public static ValidationOutcome rejected(SaleRawDlqEvent dlqEvent, SaleRejectedEvent rejectedEvent) {
        return new ValidationOutcome(false, null, dlqEvent, rejectedEvent);
    }
}
