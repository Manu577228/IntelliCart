// @vitest-environment jsdom
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { MemoryRouter } from "react-router-dom";
import { afterEach, describe, expect, it, vi } from "vitest";
import { checkoutApi, type RehearsalAttempt, type RehearsalQuote } from "./api";
import { CheckoutRehearsalView } from "./checkoutRehearsal";
import { HouseholdWorkspace } from "./workspace";

afterEach(() => { cleanup(); vi.restoreAllMocks(); sessionStorage.clear(); });

const key = "intellicart-checkout-attempt:household:account-a:household-a";
const quoteFixture: RehearsalQuote = {
  quoteId: "fixture-quote", version: "version-1", server: "food", scenario: "TIMEOUT_RECOVERABLE", expiresAt: "",
  merchant: "Rehearsal restaurant", address: "Sample Flat 2\nMarket Road, Bengaluru 560001", paymentMethod: "CASH",
  items: [{ name: "Lentil rice", quantity: 2, variant: "Mild", store: "Rehearsal restaurant", linePaise: 12050 }],
  fees: [{ label: "Delivery", amountPaise: 1050 }, { label: "Discount", amountPaise: -100 }], totalPaise: 13000
};
const initialAttempt: RehearsalAttempt = {
  quoteId: quoteFixture.quoteId, state: "UNKNOWN", detail: "No receipt found yet.", orders: [], canReconcile: true, simulated: true
};
const recoveredAttempt: RehearsalAttempt = {
  ...initialAttempt, state: "CONFIRMED", detail: "Receipt recovered.", canReconcile: false,
  orders: [{ reference: "fixture-order", store: "Rehearsal restaurant", state: "CONFIRMED" }]
};

function open() {
  vi.spyOn(checkoutApi, "status").mockResolvedValue({ available: true, mode: "rehearsal", livePlacementAvailable: false });
  const client = new QueryClient({ defaultOptions: { queries: { retry: false }, mutations: { retry: false } } });
  return render(<QueryClientProvider client={client}><MemoryRouter>
    <HouseholdWorkspace accountId="account-a" householdId="household-a" role="OWNER"><CheckoutRehearsalView /></HouseholdWorkspace>
  </MemoryRouter></QueryClientProvider>);
}

describe("checkout rehearsal controls", () => {
  it("requires explicit review and a separate submission before recovering an unknown result", async () => {
    vi.spyOn(checkoutApi, "quote").mockResolvedValue({ ...quoteFixture, expiresAt: new Date(Date.now() + 60_000).toISOString() });
    vi.spyOn(checkoutApi, "attempt").mockResolvedValue(initialAttempt);
    const confirm = vi.spyOn(checkoutApi, "confirm").mockResolvedValue(initialAttempt);
    const reconcile = vi.spyOn(checkoutApi, "reconcile").mockResolvedValue(recoveredAttempt);
    open();

    await screen.findByRole("button", { name: "Prepare rehearsal quote" });
    fireEvent.change(screen.getByRole("combobox", { name: "Rehearsal scenario" }), { target: { value: "TIMEOUT_RECOVERABLE" } });
    fireEvent.click(screen.getByRole("button", { name: "Prepare rehearsal quote" }));
    const approve = await screen.findByRole("button", { name: "Approve rehearsal quote" }) as HTMLButtonElement;
    expect(approve.disabled).toBe(true);
    expect(screen.getByText(/Sample Flat 2 Market Road/)).toBeTruthy();
    expect(screen.getByText("Cash on delivery")).toBeTruthy();
    expect(screen.getByText("₹130")).toBeTruthy();
    expect(screen.queryByRole("button", { name: "Submit rehearsal order" })).toBeNull();

    fireEvent.click(screen.getByRole("checkbox", { name: /I reviewed the items/ }));
    fireEvent.click(approve);
    const submit = screen.getByRole("button", { name: "Submit rehearsal order" });
    expect(confirm).not.toHaveBeenCalled();
    fireEvent.click(submit);

    await screen.findByText("Outcome unknown");
    expect(screen.queryByRole("button", { name: "Submit rehearsal order" })).toBeNull();
    expect(confirm.mock.calls[0]).toEqual(["household-a", "fixture-quote", "version-1", expect.stringMatching(/^[\da-f-]{36}$/)]);
    expect(sessionStorage.getItem(key)).toBe("fixture-quote");

    const recover = await screen.findByRole("button", { name: "Reconcile rehearsal" });
    fireEvent.click(recover);
    await screen.findByText("fixture-order");
    expect(confirm).toHaveBeenCalledOnce();
    expect(reconcile.mock.calls[0]?.slice(0, 2)).toEqual(["household-a", "fixture-quote"]);
  });

  it("restores receipt status from a saved reference without resubmitting", async () => {
    sessionStorage.setItem(key, "fixture-quote");
    const confirm = vi.spyOn(checkoutApi, "confirm");
    const attempt = vi.spyOn(checkoutApi, "attempt").mockResolvedValue(recoveredAttempt);
    open();
    await screen.findByText("fixture-order");
    expect(attempt.mock.calls[0]?.slice(0, 2)).toEqual(["household-a", "fixture-quote"]);
    expect(confirm).not.toHaveBeenCalled();
  });

  it("requires a fresh quote after expiry and hides the approval actions", async () => {
    vi.spyOn(checkoutApi, "quote").mockResolvedValue({ ...quoteFixture, expiresAt: new Date(Date.now() - 500).toISOString() });
    const confirm = vi.spyOn(checkoutApi, "confirm");
    open();
    fireEvent.click(await screen.findByRole("button", { name: "Prepare rehearsal quote" }));
    await screen.findByText(/quote expired/);
    expect(screen.queryByRole("button", { name: "Approve rehearsal quote" })).toBeNull();
    expect(screen.queryByRole("button", { name: "Submit rehearsal order" })).toBeNull();
    expect(confirm).not.toHaveBeenCalled();
  });
});
