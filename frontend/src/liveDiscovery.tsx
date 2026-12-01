import { useState, type ReactNode } from "react";
import { useMutation } from "@tanstack/react-query";
import { ArrowRight, CalendarDays, MapPin, Search, Ticket } from "lucide-react";
import { api } from "./api";
import { CardHeading, Empty, Feedback, Submit, values } from "./ui";

const cities = {
  Bengaluru: { latitude: 12.9716, longitude: 77.5946 },
  Mumbai: { latitude: 19.0760, longitude: 72.8777 },
  Delhi: { latitude: 28.6139, longitude: 77.2090 }
};
type City = keyof typeof cities;
type DiscoveryProps = { onError: (error: Error) => void };

function CitySelect({ city, disabled, onChange }: { city: City | ""; disabled: boolean; onChange: (city: City | "") => void }) {
  return <label>City<select required value={city} disabled={disabled}
    onChange={event => onChange(event.target.value as City | "")}>
    <option value="">Choose a city</option>
    {Object.keys(cities).map(city => <option key={city} value={city}>{city}</option>)}
  </select></label>;
}

function locations(...parts: string[]) { return parts.filter(Boolean).join(" · "); }

function currentDate() {
  const now = new Date();
  return [now.getFullYear(), now.getMonth() + 1, now.getDate()].map(value => String(value).padStart(2, "0")).join("-");
}

function DiscoveryRows({ title, source, children }: { title: string; source: string; children: ReactNode }) {
  return <section className="stack live-tile">
    <CardHeading title={title} description={source} />
    {children}
  </section>;
}

export function LiveDining({ onError }: DiscoveryProps) {
  const [city, setCity] = useState<City | "">("");
  const details = useMutation({ mutationFn: api.dineoutDetails, onError });
  const slots = useMutation({
    mutationFn: ({ restaurantId, date }: { restaurantId: string; date: string }) => api.dineoutSlots(restaurantId, date), onError
  });
  const search = useMutation({
    mutationFn: ({ query, location }: { query: string; location: City }) => api.dineoutSearch(query, cities[location]), onError
  });
  const working = search.isPending || details.isPending || slots.isPending;
  const restaurant = details.data;
  const today = currentDate();
  return <div className="stack live-discovery-pane">
    <CardHeading title="Dineout restaurants" description="Choose a city to search using its central coordinates. You can check restaurant details and available times." />
    <form className="inline-form" onSubmit={event => {
      const form = values(event);
      const query = String(form.get("query")).trim();
      if (!city || query.length < 2) return;
      details.reset();
      slots.reset();
      search.mutate({ query, location: city });
    }}>
      <CitySelect city={city} disabled={working} onChange={value => { setCity(value); search.reset(); details.reset(); slots.reset(); }} />
      <label>Restaurant or cuisine<input name="query" type="search" minLength={2} maxLength={120} required /></label>
      <Submit busy={search.isPending} disabled={!city || details.isPending || slots.isPending}><Search size={17} /> Find dining</Submit>
    </form>
    <Feedback error={search.error || details.error} />
    {search.data && <DiscoveryRows title="Dining results" source={search.data.source}>
      {search.data.items.length ? <ul className="record-list">{search.data.items.map(place =>
        <li key={place.id}><span className="feature-icon green"><MapPin size={18} /></span>
          <div><strong>{place.name}</strong><p>{locations(place.locality, place.cuisines.join(", "), place.costForTwo, place.rating)}</p></div>
          <Submit secondary disabled={working} onClick={() => { slots.reset(); details.mutate(place.id); }}>
            Details <span className="sr-only">for {place.name}</span> <ArrowRight size={16} />
          </Submit>
        </li>
      )}</ul> : <Empty>Swiggy returned no dining results for this search.</Empty>}
    </DiscoveryRows>}
    {restaurant && <section className="stack live-tile">
      <CardHeading title={restaurant.name} description={locations(restaurant.address || restaurant.locality, restaurant.cuisines.join(", "))} />
      {restaurant.description && <p>{restaurant.description}</p>}
      {restaurant.timings && <p className="muted">{restaurant.timings}</p>}
      {restaurant.amenities.length > 0 && <p className="muted">{restaurant.amenities.join(" · ")}</p>}
      <form className="inline-form" key={restaurant.id} onSubmit={event => {
        const form = values(event);
        slots.mutate({ restaurantId: restaurant.id, date: String(form.get("date")) });
      }}>
        <label>Dining date<input name="date" type="date" min={today} defaultValue={today} required /></label>
        <Submit busy={slots.isPending} disabled={search.isPending || details.isPending}><CalendarDays size={17} /> Check times</Submit>
      </form>
      <Feedback error={slots.error} />
      {slots.data && (slots.data.slots.length ? <ul className="record-list">{slots.data.slots.map((slot, index) =>
        <li key={`${slot.date}-${slot.time}-${index}`}><div><strong>{locations(slot.time, slot.meal) || "Dining time"}</strong>
          {slot.offers.length > 0 && <p>{slot.offers.map(offer => locations(offer.title, offer.displayFee || (offer.isFree === true ? "Free" : ""))).join(" · ")}</p>}</div>
          <span className={`pill ${slot.available ? "success" : "quiet"}`}>{slot.available ? "Available" : "Unavailable"}</span></li>
      )}</ul> : <Empty>Swiggy returned no times for that date.</Empty>)}
    </section>}
  </div>;
}

export function LiveScenes({ onError }: DiscoveryProps) {
  const [city, setCity] = useState<City | "">("");
  const details = useMutation({ mutationFn: api.scenesDetails, onError });
  const shows = useMutation({ mutationFn: api.scenesShows, onError });
  const collection = useMutation({ mutationFn: api.scenesCollection, onError });
  const discover = useMutation({ mutationFn: (location: City) => api.scenesDiscover(cities[location]), onError });
  const results = collection.data ?? discover.data;
  const event = details.data;
  const working = discover.isPending || collection.isPending || details.isPending || shows.isPending;
  function resetDetails() { details.reset(); shows.reset(); }
  return <div className="stack live-discovery-pane">
    <CardHeading title="Scenes events" description="Choose a city to browse events using its central coordinates, then check the venue, dates and ticket listings." />
    <form className="inline-form" onSubmit={event => {
      event.preventDefault();
      if (!city) return;
      collection.reset();
      resetDetails();
      discover.mutate(city);
    }}>
      <CitySelect city={city} disabled={working} onChange={value => { setCity(value); discover.reset(); collection.reset(); resetDetails(); }} />
      <Submit disabled={!city || collection.isPending || details.isPending || shows.isPending} busy={discover.isPending}><Ticket size={17} /> Discover events</Submit>
    </form>
    <Feedback error={discover.error || collection.error || details.error} />
    {results && <DiscoveryRows title="Event results" source={results.source}>
      {discover.data && discover.data.collections.length > 0 && <div className="submit-row" aria-label="Event collections" role="group">
        {discover.data.collections.map(item =>
          <Submit secondary key={item.id} disabled={working} onClick={() => { resetDetails(); collection.mutate(item.id); }}>{item.label}</Submit>
        )}
        {collection.data && <button className="button secondary" type="button" disabled={working}
          onClick={() => { resetDetails(); collection.reset(); }}>All results</button>}
      </div>}
      {results.events.length ? <ul className="record-list">{results.events.map(item =>
        <li key={item.id}><span className="feature-icon purple"><Ticket size={18} /></span><div>
          <strong>{item.name}</strong><p>{locations(item.venue, item.area, item.date, item.price)}</p></div>
          <Submit secondary disabled={working} onClick={() => { shows.reset(); details.mutate(item.id); }}>
            Details <span className="sr-only">for {item.name}</span> <ArrowRight size={16} />
          </Submit>
        </li>
      )}</ul> : <Empty>Swiggy returned no events for this selection.</Empty>}
    </DiscoveryRows>}
    {event && <section className="stack live-tile">
      <CardHeading title={event.name} description={locations(event.venue, event.address || event.area, event.date, event.price)} />
      <div className="submit-row"><Submit busy={shows.isPending} disabled={discover.isPending || collection.isPending || details.isPending}
        onClick={() => shows.mutate(event.id)}><CalendarDays size={17} /> Show event times</Submit></div>
      <Feedback error={shows.error} />
      {shows.data && (shows.data.shows.length ? <ul className="record-list">{shows.data.shows.map((show, index) =>
        <li key={`${show.time}-${index}`}><div><strong>{show.time || "Time unavailable"}</strong>
          {show.ticketTitles.length > 0 && <p>{show.ticketTitles.join(" · ")}</p>}</div>
          <span className="pill quiet">{show.availableSeats === null ? "Seat count unavailable" : `${show.availableSeats} seats`}</span></li>
      )}</ul> : <Empty>Swiggy returned no show times for this event.</Empty>)}
    </section>}
  </div>;
}
