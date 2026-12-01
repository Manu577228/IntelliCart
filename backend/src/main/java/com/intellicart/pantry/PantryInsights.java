package com.intellicart.pantry;

import com.intellicart.demo.DemoModels.Notification;
import com.intellicart.demo.DemoModels.Pantry;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class PantryInsights {
    private static final DateTimeFormatter DATE_LABEL = DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH);

    private PantryInsights() {}

    public static boolean expiringSoon(Pantry item, LocalDate today) {
        return item.quantity() > 0 && item.expiresOn() != null && !item.expiresOn().isBefore(today)
            && !item.expiresOn().isAfter(today.plusDays(3));
    }

    public static List<Notification> notifications(List<Pantry> pantry, LocalDate today) {
        var notices = new ArrayList<Notification>();
        for (Pantry item : pantry) {
            if (item.quantity() > 0 && item.expiresOn() != null && item.expiresOn().isBefore(today)) {
                notices.add(new Notification("expired-" + item.id(), item.name() + " is past its expiry date",
                    "This lot is excluded from meal planning.", "warning"));
            } else if (expiringSoon(item, today)) {
                notices.add(new Notification("expiry-" + item.id(), item.name() + " expires soon",
                    "Use before " + item.expiresOn().format(DATE_LABEL) + ".", "warning"));
            }
            if (item.quantity() <= item.lowStockThreshold()) {
                notices.add(new Notification("stock-" + item.id(), item.name() + " is low",
                    "Current inventory is at or below your low-stock threshold.", "info"));
            }
        }
        return List.copyOf(notices);
    }
}
