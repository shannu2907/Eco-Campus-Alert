package com.campus;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

public class MobileAlertObserver {

    private static final String BRIDGE_URL = "http://localhost:4000/alert";
    private static final double HIGH_ENERGY_THRESHOLD_KWH = 50.0;

    private static final HttpClient httpClient = HttpClient.newHttpClient();
    private static final DateTimeFormatter fmt = DateTimeFormatter.ofPattern("MMM dd, HH:mm");

    // 1. Sends complete booking details + automatic High-Energy check
    public static void sendBookingAlert(String venueName, String bookedBy, LocalDateTime start,
                                        LocalDateTime end, double durationHours, double projectedKwh,
                                        String purpose) {
        boolean isHighEnergy = projectedKwh >= HIGH_ENERGY_THRESHOLD_KWH;
        String alertType = isHighEnergy ? "HIGH_ENERGY" : "BOOKING";

        String title = isHighEnergy
                ? "⚡ HIGH ENERGY BOOKING: " + venueName
                : "✅ Venue Booked: " + venueName;

        String body = String.format(
                "Organizer: %s\nEvent: %s\nSlot: %s → %s (%.1f hrs)\nEst. Power: %.2f kWh%s",
                bookedBy,
                purpose,
                start.format(fmt),
                end.format(fmt),
                durationHours,
                projectedKwh,
                isHighEnergy ? "\n⚠️ Exceeds 50 kWh threshold! High HVAC/AC load." : ""
        );

        dispatchToBridge(alertType, title, body, isHighEnergy);
    }

    // 2. Sends scheduling conflicts, capacity blocks, cancellations, or system errors to phone
    public static void sendErrorOrWarningAlert(String errorCategory, String details) {
        String title = "🚨 " + errorCategory;
        dispatchToBridge("ERROR", title, details, false);
    }

    private static void dispatchToBridge(String alertType, String title, String body, boolean highEnergy) {
        String jsonPayload = String.format(
                "{\"type\":\"%s\",\"title\":\"%s\",\"body\":\"%s\",\"highEnergy\":%b}",
                escapeJson(alertType),
                escapeJson(title),
                escapeJson(body),
                highEnergy
        );

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(BRIDGE_URL))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(jsonPayload))
                .build();

        httpClient.sendAsync(request, HttpResponse.BodyHandlers.ofString())
                .thenAccept(res -> System.out.println("📱 Mobile Alert Sent [" + alertType + "] (HTTP " + res.statusCode() + ")"))
                .exceptionally(err -> {
                    System.err.println("⚠️ Alert bridge offline: " + err.getMessage());
                    return null;
                });
    }

    private static String escapeJson(String text) {
        return text.replace("\\", "\\\\")
                   .replace("\"", "\\\"")
                   .replace("\n", "\\n");
    }
}