// @vitest-environment jsdom
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { MemoryRouter } from "react-router-dom";
import { afterEach, expect, it, vi } from "vitest";
import type { Plan, PlanRequest } from "./api";
import { AssistantView } from "./workflows";
import { HouseholdWorkspace } from "./workspace";

afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
  document.cookie = "XSRF-TOKEN=; max-age=0";
});

it("keeps model previews out of the active shopping plan until the user saves", async () => {
  document.cookie = "XSRF-TOKEN=account-token";
  const input: PlanRequest = { days: 1, servings: 2, vegetarian: true, excludedAllergens: [], maxPrepMinutes: 35, budgetPaise: 50000 };
  const plan: Plan = { ...input, meals: [], needs: [{ ingredient: "rice", quantity: 200, unit: "G", mandatory: true }],
    estimatedCostPaise: 3000, withinBudget: true, explanation: "Preview" };
  const fetcher = vi.fn(async (path: string) => {
    if (path === "/api/household/assistant/status") return Response.json({ modelAvailable: true });
    if (path === "/api/household/assistant/stream") return new Response("event: reply\ndata: " + JSON.stringify({
      intent: "MEAL_PLAN", reply: "Review this plan", mode: "model", plan, planInput: input, needsClarification: false
    }) + "\n\n");
    if (path === "/api/household/plan") return Response.json({ ...plan, explanation: "Saved plan" });
    throw new Error("Unexpected fixture request " + path);
  });
  vi.stubGlobal("fetch", fetcher);
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  render(<QueryClientProvider client={client}><MemoryRouter>
    <HouseholdWorkspace accountId="person-a" householdId="household-a" role="OWNER"><AssistantView /></HouseholdWorkspace>
  </MemoryRouter></QueryClientProvider>);
  const consent = await screen.findByRole("checkbox", { name: "Send this message to the configured model provider" });
  expect((consent as HTMLInputElement).checked).toBe(false);
  fireEvent.click(consent);
  fireEvent.change(screen.getByRole("textbox", { name: "Your message" }), { target: { value: "Plan for two." } });
  fireEvent.click(screen.getByRole("button", { name: "Send" }));
  const save = await screen.findByRole("button", { name: "Save household plan" });
  expect(screen.queryByRole("link", { name: "Find best prices" })).toBeNull();
  expect(fetcher.mock.calls.some(call => call[0] === "/api/household/plan")).toBe(false);
  fireEvent.click(save);
  await waitFor(() => expect(screen.getByRole("link", { name: "Find best prices" }).getAttribute("href")).toBe("/home/budget"));
  expect(screen.getByText("Saved plan")).toBeTruthy();
});
