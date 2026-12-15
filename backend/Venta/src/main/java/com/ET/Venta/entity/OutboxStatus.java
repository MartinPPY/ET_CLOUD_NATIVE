package com.ET.Venta.entity;

public enum OutboxStatus {
    PENDING,
    PUBLISHED,
    /** Exceeded app.outbox.max-retries: still retried with the maximum backoff, but alerted. */
    FAILED
}
