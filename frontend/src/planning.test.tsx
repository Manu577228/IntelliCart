// @vitest-environment jsdom
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { MemoryRouter } from "react-router-dom";
import { afterEach, describe, expect, it, vi } from "vitest";
import { api, type Cart } from "./api";
import { CartView } from "./planning";

afterEach(() => { cleanup(); vi.restoreAllMocks(); });

describe("cart consent", () => {
  it("requires consent for the current version before approval and simulates after approval", async () => {
    let cart: Cart = {
      id: "cart-example", state: "REVIEW_REQUIRED", version: 2,
      items: [{ productId: "rice", name: "Rice", quantity: 1, packQuantity: 500, unit: "G", unitPricePaise: 8000, totalPaise: 8000 }],
      subtotalPaise: 8000, deliveryFeePaise: 2500, totalPaise: 10500, deliveryLabel: "Demo address",
      expiresAt: null, confirmationId: null
    };
    vi.spyOn(api, "cart").mockImplementation(async () => cart);
    const approval = vi.spyOn(api, "approve").mockImplementation(async () => {
      cart = { ...cart, state: "APPROVED", version: 3 };
      return cart;
    });
    const checkout = vi.spyOn(api, "simulate").mockImplementation(async () => {
      cart = { ...cart, state: "CONFIRMED", version: 4, confirmationId: "demo-receipt" };
      return cart;
    });
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(<MemoryRouter><QueryClientProvider client={client}><CartView /></QueryClientProvider></MemoryRouter>);
    const button = (await screen.findByRole("button", { name: "Approve simulated cart" })) as HTMLButtonElement;
    expect(button.disabled).toBe(true);
    expect(screen.queryByRole("button", { name: "Simulate checkout" })).toBeNull();
    fireEvent.click(screen.getByRole("checkbox", { name: "I approve this simulated cart and total." }));
    expect(button.disabled).toBe(false);
    fireEvent.click(button);
    await waitFor(() => expect(approval.mock.calls).toEqual([[2, expect.anything()]]));
    fireEvent.click(await screen.findByRole("button", { name: "Simulate checkout" }));
    expect(await screen.findByText("Simulated checkout confirmed")).toBeTruthy();
    expect(checkout.mock.calls).toEqual([[3, expect.stringMatching(/[a-f\d-]{36}/)]]);
  });
});
