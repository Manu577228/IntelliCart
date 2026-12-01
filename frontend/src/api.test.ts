// @vitest-environment jsdom
import { afterEach, describe, expect, it, vi } from "vitest";
import { accountApi, api, budgetPaise, createWorkspaceApi, money, paise } from "./api";

describe("Indian rupee input", () => {
  it("parses decimal user input without rounding monetary values", () => {
    expect(paise("0.01")).toBe(1);
    expect(paise("12.3")).toBe(1230);
    expect(paise(" 2000 ")).toBe(200000);
    expect(money(200050)).toBe("₹2,000.50");
  });

  it.each(["-1", "1.005", "one", "2,000", "", "1e2"])("rejects invalid input %s", value => {
    expect(() => paise(value)).toThrow("valid amount");
  });

  it("enforces service boundaries on paid and budget amounts", () => {
    expect(budgetPaise("100000")).toBe(10000000);
    expect(() => budgetPaise("100000.01")).toThrow();
    expect(() => budgetPaise("0")).toThrow();
  });
});


afterEach(() => {
  vi.unstubAllGlobals();
  document.cookie = "XSRF-TOKEN=; max-age=0";
});

describe("API transport", () => {
  it("carries CSRF protection and consumes a reply split across SSE chunks", async () => {
    document.cookie = "XSRF-TOKEN=example-token";
    const reply = { intent: "PANTRY_STATUS", reply: "Check your pantry", plan: null, needsClarification: false };
    const encoder = new TextEncoder();
    const stream = new ReadableStream({
      start(controller) {
        controller.enqueue(encoder.encode("event: re"));
        controller.enqueue(encoder.encode(`ply\r\ndata: ${JSON.stringify(reply)}\r\n\r\n`));
        controller.close();
      }
    });
    const fetcher = vi.fn().mockResolvedValue(new Response(stream));
    vi.stubGlobal("fetch", fetcher);
    await expect(api.assistant("What is expiring?")).resolves.toEqual(reply);
    expect(fetcher).toHaveBeenCalledWith("/api/demo/assistant/stream", expect.objectContaining({
      method: "POST", credentials: "same-origin",
      headers: expect.objectContaining({ Accept: expect.stringContaining("text/event-stream"), "X-XSRF-TOKEN": "example-token" })
    }));
  });

  it("refreshes an expired session without replaying a checkout", async () => {
    document.cookie = "XSRF-TOKEN=stale-token";
    const fetcher = vi.fn()
      .mockResolvedValueOnce(new Response("{}", { status: 403 }))
      .mockResolvedValueOnce(new Response("{}"));
    vi.stubGlobal("fetch", fetcher);
    await expect(api.simulate(2, "nonsecret-idempotency-key")).rejects.toThrow("session rejected");
    expect(fetcher.mock.calls.map(call => [call[0], call[1].method])).toEqual([
      ["/api/demo/cart/simulate", "POST"],
      ["/api/demo/dashboard", "GET"]
    ]);
  });
});

describe("household and provider routing", () => {
  it("boots CSRF from the account and binds the pantry write to the selected household", async () => {
    const fetcher = vi.fn()
      .mockImplementationOnce(async () => {
        document.cookie = "XSRF-TOKEN=account-token";
        return Response.json({ enabled: true });
      })
      .mockResolvedValueOnce(Response.json([]));
    vi.stubGlobal("fetch", fetcher);
    const input = { name: "Brown rice", quantity: 600, unit: "G" as const, expiresOn: null, lowStockThreshold: 50 };
    await createWorkspaceApi("household-a").addPantry(input);
    expect(fetcher.mock.calls).toEqual([
      ["/api/account/session", expect.objectContaining({ method: "GET", headers: { Accept: "application/json" } })],
      ["/api/household/pantry", expect.objectContaining({ method: "POST", body: JSON.stringify(input),
        headers: expect.objectContaining({ "X-IntelliCart-Household": "household-a", "X-XSRF-TOKEN": "account-token" })
      })]
    ]);
  });

  it("normalizes a new household's empty plan response into usable query data", async () => {
    const fetcher = vi.fn().mockResolvedValue(new Response(null, { status: 204 }));
    vi.stubGlobal("fetch", fetcher);
    await expect(createWorkspaceApi("household-b").plan()).resolves.toBeNull();
    expect(fetcher).toHaveBeenCalledWith("/api/household/plan", expect.objectContaining({
      headers: expect.objectContaining({ "X-IntelliCart-Household": "household-b" })
    }));
  });

  it("keeps the itemized bill in the chosen household and group", async () => {
    document.cookie = "XSRF-TOKEN=account-token";
    const fetcher = vi.fn().mockResolvedValue(Response.json({}));
    vi.stubGlobal("fetch", fetcher);
    const members = [{ userId: "person-a", weight: 1, paidPaise: 1000 }, { userId: "person-b", weight: 2, paidPaise: 0 }];
    const items = [{ name: "Tea", amountPaise: 900, members: [{ userId: "person-a", weight: 1 }] }];
    const breakdown = { subtotalPaise: 900, taxPaise: 100, deliveryPaise: 0, discountPaise: 0 };
    await accountApi.settle("household-a", "group-b", 1000, members, breakdown, items);
    expect(fetcher).toHaveBeenCalledWith("/api/households/household-a/groups/group-b/settle", expect.objectContaining({
      method: "POST", body: JSON.stringify({ totalPaise: 1000, members, ...breakdown, items })
    }));
  });

  it("passes chosen coordinates to the discovery operation", async () => {
    document.cookie = "XSRF-TOKEN=account-token";
    const fetcher = vi.fn().mockResolvedValue(Response.json({ source: "Swiggy Dineout", items: [] }));
    vi.stubGlobal("fetch", fetcher);
    await expect(api.dineoutSearch("South Indian", { latitude: 12.9716, longitude: 77.5946 })).resolves.toEqual({ source: "Swiggy Dineout", items: [] });
    expect(fetcher).toHaveBeenCalledWith("/api/integrations/swiggy/dineout/search", expect.objectContaining({
      method: "POST", body: JSON.stringify({ query: "South Indian", latitude: 12.9716, longitude: 77.5946 })
    }));
  });
});
