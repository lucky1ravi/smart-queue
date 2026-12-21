package com.smartqueue.model;
public enum TokenStatus {
    WAITING, CALLED, SERVING, HELD, SKIPPED, COMPLETED, CANCELLED;
    public boolean isOpen() { return this == WAITING || this == CALLED || this == SERVING || this == HELD; }
}
