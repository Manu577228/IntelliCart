package com.intellicart.mcp;

import static com.intellicart.mcp.SwiggyGateway.optionalString;
import static com.intellicart.mcp.SwiggyGateway.plainDecimal;
import static com.intellicart.mcp.SwiggyGateway.requiredArray;
import static com.intellicart.mcp.SwiggyGateway.requiredId;
import static com.intellicart.mcp.SwiggyGateway.requiredString;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class SwiggyDiscovery {
    private static final int MAX_SELECTIONS = 200;
    private static final Duration SELECTION_LIFETIME = Duration.ofMinutes(10);
    private static final SwiggyGateway.Server DINEOUT = SwiggyGateway.Server.DINEOUT;
    private static final SwiggyGateway.Server SCENES = SwiggyGateway.Server.SCENES;

    private final SwiggyGateway gateway;

    SwiggyDiscovery(SwiggyGateway gateway) {
        this.gateway = gateway;
    }

    record Coordinates(double latitude, double longitude) {
        static Coordinates validate(Double latitude, Double longitude) {
            if (latitude == null || longitude == null || !Double.isFinite(latitude) || !Double.isFinite(longitude)
                    || Math.abs(latitude) > 90 || Math.abs(longitude) > 180) {
                throw SwiggyFailure.invalid("Select a city or enter valid latitude and longitude.");
            }
            return new Coordinates(latitude, longitude);
        }

        Map<String, Object> arguments(Map<String, ?> fields) {
            var result = new LinkedHashMap<String, Object>(fields);
            result.put("latitude", latitude);
            result.put("longitude", longitude);
            return result;
        }

        static Coordinates resolve(JsonNode data, Coordinates requested) {
            JsonNode lat = data.path("latitude");
            JsonNode lng = data.path("longitude");
            if (lat.isMissingNode() && lng.isMissingNode()) return requested;
            if (!lat.isNumber() || !lng.isNumber()) throw SwiggyFailure.malformed();
            double latitude = lat.doubleValue();
            double longitude = lng.doubleValue();
            if (!Double.isFinite(latitude) || !Double.isFinite(longitude)
                    || Math.abs(latitude) > 90 || Math.abs(longitude) > 180) throw SwiggyFailure.malformed();
            return new Coordinates(latitude, longitude);
        }
    }

    record DineoutItem(String id, String name, List<String> cuisines, String locality, String costForTwo, String rating) {}
    record DineoutPage(String source, List<DineoutItem> items) {}
    record DineoutDetails(String id, String name, List<String> cuisines, String locality, String address,
                          String costForTwo, String rating, String timings, String description, List<String> amenities) {}
    record Offer(String title, String displayFee, Boolean isFree) {}
    record Slot(String date, String time, String meal, boolean available, List<Offer> offers) {}
    record Slots(List<Slot> slots) {}
    record Event(String id, String name, String venue, String area, String date, String price) {}
    record Collection(String id, String label) {}
    record EventsPage(String source, List<Event> events, List<Collection> collections) {}
    record EventDetails(String id, String name, String venue, String area, String address, String date, String price) {}
    record Show(String time, Integer availableSeats, List<String> ticketTitles) {}
    record Shows(List<Show> shows) {}

    private enum Kind { RESTAURANT, EVENT, COLLECTION }

    private record Selection(Kind kind, String providerId, Coordinates location, String venueId, Instant expiresAt) {}

    static final class Selections {
        private final LinkedHashMap<String, Selection> entries = new LinkedHashMap<>();

        private String remember(Kind kind, String providerId, Coordinates location) {
            Instant now = Instant.now();
            entries.values().removeIf(item -> !item.expiresAt().isAfter(now));
            if (entries.size() >= MAX_SELECTIONS) entries.pollFirstEntry();
            String id = UUID.randomUUID().toString();
            entries.put(id, new Selection(kind, providerId, location, null, now.plus(SELECTION_LIFETIME)));
            return id;
        }

        private Selection require(String id, Kind kind) {
            Selection item = entries.get(id);
            if (item == null || item.kind() != kind || !item.expiresAt().isAfter(Instant.now())) {
                throw SwiggyFailure.invalid("Choose a result from your current discovery session.");
            }
            return item;
        }

        private void venue(String id, Selection event, String venueId) {
            entries.put(id, new Selection(event.kind(), event.providerId(), event.location(), venueId, event.expiresAt()));
        }
    }

    DineoutPage restaurants(SwiggyGateway.Connection connection, String query, Coordinates location) {
        return gateway.discover(connection, DINEOUT, (selections, read) -> {
            JsonNode data = read.call("search_restaurants_dineout", location.arguments(Map.of("query", query)));
            Coordinates resolved = Coordinates.resolve(data, location);
            List<DineoutItem> items = new ArrayList<>();
            for (JsonNode item : requiredArray(data.path("restaurants"), 30)) {
                String providerId = requiredId(item.path("id"));
                String name = requiredString(item.path("name"), 240);
                items.add(new DineoutItem(selections.remember(Kind.RESTAURANT, providerId, resolved), name,
                        stringList(item.path("cuisine"), 16), text(item, "locality", 160), text(item, "costForTwo", 80),
                        text(item.path("rating"), "value", 20)));
            }
            return new DineoutPage(DINEOUT.source, List.copyOf(items));
        });
    }

    DineoutDetails restaurant(SwiggyGateway.Connection connection, String restaurantId) {
        return gateway.discover(connection, DINEOUT, (selections, read) -> {
            Selection selected = selections.require(restaurantId, Kind.RESTAURANT);
            JsonNode data = read.call("get_restaurant_details",
                    selected.location().arguments(Map.of("restaurantId", selected.providerId()))).path("data");
            if (!selected.providerId().equals(requiredId(data.path("restaurantId")))) throw SwiggyFailure.malformed();
            JsonNode item = data.path("restaurant");
            String ratingText = plainDecimal(item.path("avgRating"), 3, 5);
            return new DineoutDetails(restaurantId, requiredString(item.path("name"), 240),
                    stringList(item.path("cuisines"), 16), text(item, "locality", 160), text(item, "address", 500),
                    text(item, "costForTwo", 80), ratingText == null ? "" : ratingText, text(item, "timings", 240),
                    text(item, "description", 800), stringList(data.path("amenities"), 24));
        });
    }

    Slots slots(SwiggyGateway.Connection connection, String restaurantId, String date) {
        return gateway.discover(connection, DINEOUT, (selections, read) -> {
            Selection selected = selections.require(restaurantId, Kind.RESTAURANT);
            JsonNode data = read.call("get_available_slots",
                    selected.location().arguments(Map.of("restaurantId", selected.providerId(), "date", date)));
            if (!selected.providerId().equals(requiredId(data.path("restaurantId")))) throw SwiggyFailure.malformed();
            List<Slot> result = new ArrayList<>();
            for (JsonNode slot : requiredArray(data.path("slots"), 700)) {
                List<Offer> offers = new ArrayList<>();
                for (JsonNode deal : requiredArray(slot.path("deals"), 50)) {
                    String title = text(deal, "title", 240);
                    if (!title.isEmpty()) offers.add(new Offer(title, displayFee(deal), free(deal)));
                }
                Integer inventory = nonnegativeInt(slot.path("availableInventory"));
                if (inventory == null) throw SwiggyFailure.malformed();
                result.add(new Slot(text(slot, "dateStr", 20), requiredString(slot.path("displayTime"), 80),
                        text(slot, "slotGroupName", 60), inventory > 0, List.copyOf(offers)));
            }
            return new Slots(List.copyOf(result));
        });
    }

    EventsPage events(SwiggyGateway.Connection connection, Coordinates location) {
        return gateway.discover(connection, SCENES, (selections, read) -> {
            JsonNode data = read.call("discover_events", location.arguments(Map.of()));
            List<Collection> collections = new ArrayList<>();
            for (JsonNode chip : requiredArray(data.path("collectionChips"), 35)) {
                collections.add(new Collection(selections.remember(Kind.COLLECTION,
                        requiredId(chip.path("collectionIdentifier")), location), requiredString(chip.path("label"), 100)));
            }
            return new EventsPage(SCENES.source, projectEvents(selections, location, data), List.copyOf(collections));
        });
    }

    EventsPage collection(SwiggyGateway.Connection connection, String collectionId) {
        return gateway.discover(connection, SCENES, (selections, read) -> {
            Selection selected = selections.require(collectionId, Kind.COLLECTION);
            JsonNode data = read.call("get_events_collection",
                    selected.location().arguments(Map.of("collectionIdentifier", selected.providerId())));
            return new EventsPage(SCENES.source, projectEvents(selections, selected.location(), data), List.of());
        });
    }

    EventDetails event(SwiggyGateway.Connection connection, String eventId) {
        return gateway.discover(connection, SCENES, (selections, read) -> {
            Selection selected = selections.require(eventId, Kind.EVENT);
            JsonNode item = read.call("get_event_details",
                    selected.location().arguments(Map.of("eventId", selected.providerId())));
            if (!selected.providerId().equals(requiredId(item.path("eventId")))) throw SwiggyFailure.malformed();
            String venueId = requiredId(item.path("venueId"));
            String name = requiredString(item.path("eventName"), 240);
            selections.venue(eventId, selected, venueId);
            return new EventDetails(eventId, name, text(item, "venueName", 160), text(item, "area", 160),
                    text(item, "formattedAddress", 500), text(item, "upcomingDate", 100), text(item, "price", 80));
        });
    }

    Shows shows(SwiggyGateway.Connection connection, String eventId) {
        return gateway.discover(connection, SCENES, (selections, read) -> {
            Selection selected = selections.require(eventId, Kind.EVENT);
            if (selected.venueId() == null) throw SwiggyFailure.invalid("Open the selected event details before requesting its show times.");
            JsonNode listing = read.call("list_event_shows", selected.location().arguments(
                    Map.of("eventId", selected.providerId(), "venueId", selected.venueId()))).path("eventShowListing");
            if (!listing.isObject()) throw SwiggyFailure.malformed();
            JsonNode groups = listing.path("dateGroupedEventShow");
            if (groups.isMissingNode() || groups.isNull()) return new Shows(List.of());
            List<Show> shows = new ArrayList<>();
            for (JsonNode group : requiredArray(groups, 30)) {
                JsonNode entries = group.path("eventShow");
                if (!entries.isArray()) continue;
                for (JsonNode show : requiredArray(entries, 100)) {
                    if (shows.size() == 100) return new Shows(List.copyOf(shows));
                    String time = optionalString(show.path("show_time_ist"), 100);
                    if (time == null) continue;
                    List<String> titles = new ArrayList<>();
                    JsonNode tickets = show.path("tickets");
                    if (tickets.isArray()) {
                        for (JsonNode ticket : requiredArray(tickets, 40)) {
                            String title = optionalString(ticket.path("ticketTitle"), 180);
                            if (title != null) titles.add(title);
                        }
                    }
                    shows.add(new Show(time, nonnegativeInt(show.path("availableSeats")), List.copyOf(titles)));
                }
            }
            return new Shows(List.copyOf(shows));
        });
    }

    private static List<Event> projectEvents(Selections selections, Coordinates location, JsonNode data) {
        List<Event> items = new ArrayList<>();
        for (JsonNode item : requiredArray(data.path("events"), 150)) {
            String providerId = requiredId(item.path("eventId"));
            String name = requiredString(item.path("eventName"), 240);
            items.add(new Event(selections.remember(Kind.EVENT, providerId, location), name, text(item, "venueName", 160),
                    text(item, "area", 160), text(item, "date", 100), text(item, "price", 80)));
        }
        return List.copyOf(items);
    }

    private static List<String> stringList(JsonNode node, int limit) {
        if (!node.isArray()) return List.of();
        List<String> items = new ArrayList<>();
        for (JsonNode item : node) {
            if (items.size() == limit) break;
            String value = optionalString(item, 160);
            if (value != null) items.add(value);
        }
        return List.copyOf(items);
    }

    private static String text(JsonNode node, String field, int max) {
        String value = optionalString(node.path(field), max);
        return value == null ? "" : value;
    }

    private static String displayFee(JsonNode deal) {
        String display = text(deal, "displayFee", 80);
        if (!display.isEmpty()) return display;
        String price = plainDecimal(deal.path("bookingPrice"), 2, 1_000_000);
        return price != null && !"0".equals(price) ? "₹" + price : "";
    }

    private static Boolean free(JsonNode deal) {
        JsonNode cost = deal.path("bookingPrice");
        if (cost.isNumber() && cost.decimalValue().signum() > 0) return false;
        JsonNode value = deal.path("isFree");
        return value.isBoolean() ? value.booleanValue() : null;
    }

    private static Integer nonnegativeInt(JsonNode node) {
        return node.isIntegralNumber() && node.canConvertToInt() && node.intValue() >= 0 ? node.intValue() : null;
    }
}
