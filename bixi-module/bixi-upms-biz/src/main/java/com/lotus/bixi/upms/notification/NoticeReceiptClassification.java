package com.lotus.bixi.upms.notification;

import java.util.Locale;

/**
 * Provider-neutral interpretation of an asynchronous delivery receipt.
 *
 * <p>The distinction is deliberately coarse: a provider may prove success,
 * prove failure, or leave the outcome unknown.  Raw provider status text is
 * never used as an operational state.</p>
 */
public enum NoticeReceiptClassification {
    REMOTE_CONFIRMED_SUCCESS,
    REMOTE_CONFIRMED_FAILURE,
    UNKNOWN;

    public static NoticeReceiptClassification fromStatus(String status) {
        if (status == null || status.isBlank()) return UNKNOWN;
        String normalized = status.trim().replace('-', '_').replace(' ', '_').toUpperCase(Locale.ROOT);
        return switch (normalized) {
            case "DELIVERED", "SUCCESS", "SUCCEEDED", "OK" -> REMOTE_CONFIRMED_SUCCESS;
            case "FAILED", "FAILURE", "ERROR", "BOUNCED", "REJECTED" -> REMOTE_CONFIRMED_FAILURE;
            default -> UNKNOWN;
        };
    }
}
