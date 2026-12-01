export type Unit = "G" | "ML" | "EACH";
export type Pantry = {
  id: string; name: string; quantity: number; unit: Unit; expiresOn: string | null;
  lowStockThreshold: number;
};
export type Need = { ingredient: string; quantity: number; unit: Unit; mandatory: boolean };
export type Meal = {
  day: string; name: string; prepMinutes: number; vegetarian: boolean;
  ingredients: Need[];
};
export type Plan = {
  days: number; servings: number; meals: Meal[]; needs: Need[];
  estimatedCostPaise: number; budgetPaise: number; withinBudget: boolean; explanation: string;
};
export type PlanRequest = {
  days: number; servings: number; vegetarian: boolean;
  excludedAllergens: string[]; maxPrepMinutes: number; budgetPaise: number;
};
export type Item = {
  productId: string; name: string; quantity: number; packQuantity: number; unit: Unit;
  unitPricePaise: number; totalPaise: number;
};
export type Selection = { productId: string; quantity: number };
export type CartState =
  "DRAFT" | "PLANNED" | "REVIEW_REQUIRED" | "APPROVED" | "EXECUTING" |
  "CONFIRMED" | "FAILED" | "EXPIRED" | "CANCELLED" | "UNKNOWN_OUTCOME";
export type Cart = {
  id: string; state: CartState; version: number; items: Item[]; subtotalPaise: number;
  deliveryFeePaise: number; totalPaise: number; deliveryLabel: string;
  expiresAt: string | null; confirmationId: string | null;
};
export type Analytics = {
  weekly: Array<{ label: string; spentPaise: number }>; spentPaise: number;
  budgetPaise: number; confirmedCarts: number; inventoryMovements: number;
};
export type Dashboard = {
  householdName: string; memberCount: number; budgetPaise: number; spentPaise: number;
  pantryCount: number; expiringCount: number; mealsPlanned: number; shoppingCount: number;
  pantry: Pantry[]; plan: Plan | null; cart: Cart; analytics: Analytics;
};
export type Pack = {
  id: string; name: string; ingredient: string; quantity: number;
  unit: Unit; pricePaise: number; category: string;
};
export type Optimization = {
  items: Item[]; unfulfilled: Need[]; totalPaise: number; remainingPaise: number;
  explanation: string;
};
export type Notification = { id: string; title: string; description: string; severity: string };
export type SpendingRecord = { id: string; label: string; amountPaise: number; spentOn: string };
export type AssistantHistory = { id: string; message: string; reply: AssistantReply; createdAt: string };
export type AssistantReply = { intent: string; reply: string; plan: Plan | null; needsClarification: boolean; mode?: "model" | "rules"; planInput?: PlanRequest | null };
export type Restaurant = { id: string; name: string; cuisine: string; pricePaise: number; deliveryMinutes: number; description: string };
export type SplitMember = { name: string; weight: number; paidPaise: number };
export type Split = {
  shares: Array<{ name: string; owedPaise: number; paidPaise: number }>;
  settlements: Array<{ from: string; to: string; amountPaise: number }>;
};
export type Status = { enabled: boolean; connected: boolean; mode: string };
export type Server = "food" | "instamart";
export type Address = { id: string; label: string };
export type LiveSearch = { items: Array<{ id: string | null; name: string; detail: string; available: boolean | null }>; source: string };
export type Capabilities = { tools: string[]; source: string };

export type Forecast = {
  ingredient: string; unit: Unit; samples: number; averagePerDay: number;
  daysRemaining: number | null; confidence: string;
};

export class ApiError extends Error {
  constructor(readonly status: number, message: string) { super(message); }
}

function token() {
  const cookie = document.cookie.split(";").map(value => value.trim())
    .find(value => value.startsWith("XSRF-TOKEN="));
  try { return cookie && decodeURIComponent(cookie.slice("XSRF-TOKEN=".length)); }
  catch { return undefined; }
}

type RequestScope = { csrfPath: string; householdId?: string };
const demoScope: RequestScope = { csrfPath: "/api/demo/dashboard" };
const accountScope: RequestScope = { csrfPath: "/api/account/session" };

async function send(path: string, data?: unknown, accept = "application/json", scope = demoScope): Promise<Response> {
  if (data !== undefined && !token()) await request(scope.csrfPath, undefined, scope.householdId ? accountScope : scope);
  const csrf = token();
  const response = await fetch(path, {
    method: data === undefined ? "GET" : "POST",
    credentials: "same-origin",
    headers: {
      Accept: accept,
      ...(scope.householdId && { "X-IntelliCart-Household": scope.householdId }),
      ...(data !== undefined && { "Content-Type": "application/json" }),
      ...(data !== undefined && csrf && { "X-XSRF-TOKEN": csrf })
    },
    body: data === undefined ? undefined : JSON.stringify(data)
  }).catch(() => {
    throw new Error("The service could not be reached. Check your connection and try again.");
  });
  if (!response.ok) {
    const body = await response.json().catch(() => null);
    if (response.status === 403 && data !== undefined && !body?.detail) {
      await request(scope.csrfPath, undefined, scope.householdId ? accountScope : scope).catch(() => undefined);
      throw new ApiError(403, "This session rejected the change. Refresh the page and review your work before trying again.");
    }
    throw new ApiError(response.status, body?.detail || body?.message || `Request failed (${response.status}). Try again when the service is available.`);
  }
  return response;
}

async function request<T>(path: string, data?: unknown, scope = demoScope): Promise<T> {
  const response = await send(path, data, "application/json", scope);
  if (response.status === 204) return undefined as T;
  return response.json();
}

async function streamAssistant(prefix: string, message: string, useModel: boolean, saveHistory: boolean, scope: RequestScope): Promise<AssistantReply> {
  const response = await send(`${prefix}/assistant/stream`, { message, ...(useModel && { useModel }), ...(saveHistory && { saveHistory }) },
    "text/event-stream, application/problem+json", scope);
  if (!response.body) throw new Error("The assistant returned an empty response.");
  const reader = response.body.getReader();
  const decoder = new TextDecoder();
  let frames = "";
  try {
    while (true) {
      const { done, value } = await reader.read();
      frames += decoder.decode(value, { stream: !done });
      const events = frames.split(/\r?\n\r?\n/);
      frames = events.pop() || "";
      if (done && frames) events.push(frames);
      for (const event of events) {
        const lines = event.split(/\r?\n/);
        if (!lines.some(line => /^event:\s*reply$/.test(line))) continue;
        const payload = lines.filter(line => line.startsWith("data:")).map(line => line.slice(5).trimStart()).join("\n");
        return JSON.parse(payload) as AssistantReply;
      }
      if (done) throw new Error("The assistant response ended early. Try sending your request again.");
    }
  } finally {
    await reader.cancel().catch(() => undefined);
    reader.releaseLock();
  }
}

export function createWorkspaceApi(householdId?: string) {
  const prefix = householdId ? "/api/household" : "/api/demo";
  const scope = householdId ? { ...accountScope, householdId } : demoScope;
  const workspace = <T>(path: string, data?: unknown) => request<T>(`${prefix}/${path}`, data, scope);
  return {
    dashboard: () => workspace<Dashboard>("dashboard"),
    pantry: () => workspace<Pantry[]>("pantry"),
    addPantry: (input: Omit<Pantry, "id">) => workspace<Pantry[]>("pantry", input),
    adjustPantry: (id: string, delta: number) => workspace<Pantry[]>(`pantry/${encodeURIComponent(id)}/adjust`, { delta }),
    plan: async () => (await workspace<Plan | null>("plan")) ?? null,
    generatePlan: (input: PlanRequest) => workspace<Plan>("plan", input),
    catalog: () => workspace<Pack[]>("catalog"),
    restaurants: () => workspace<Restaurant[]>("restaurants"),
    optimize: (budgetPaise: number) => workspace<Optimization>("optimize", { budgetPaise }),
    cart: () => workspace<Cart>("cart"),
    review: (budgetPaise: number, selections?: Selection[]) => workspace<Cart>("cart/review", { budgetPaise, selections }),
    approve: (version: number) => workspace<Cart>("cart/approve", { version, accepted: true }),
    simulate: (version: number, idempotencyKey: string) => workspace<Cart>("cart/simulate", { version, idempotencyKey }),
    analytics: () => workspace<Analytics>("analytics"),
    notifications: () => workspace<Notification[]>("notifications"),
    assistant: (message: string, useModel = false, saveHistory = false) =>
      streamAssistant(prefix, message, Boolean(householdId && useModel), Boolean(householdId && saveHistory), scope),
    assistantHistory: () => workspace<AssistantHistory[]>("assistant/history"),
    clearAssistantHistory: () => workspace<void>("assistant/history/clear", {}),
    spending: () => workspace<SpendingRecord[]>("spending"),
    recordSpending: (input: Omit<SpendingRecord, "id">) => workspace<SpendingRecord[]>("spending", input),
    assistantStatus: () => workspace<{ modelAvailable: boolean; provider?: "openai" | "ollama" | null }>("assistant/status"),
    forecast: () => workspace<Forecast[]>("forecast"),
    exportDemo: () => workspace<Record<string, unknown>>("session/export"),
    split: (totalPaise: number, members: SplitMember[]) => workspace<Split>("groups/split", { totalPaise, members }),
    reset: () => workspace<Dashboard>("reset", {})
  };
}

const live = <T>(path: string, data?: unknown) => request<T>(`/api/integrations/swiggy/${path}`, data);

export const api = {
  ...createWorkspaceApi(),
  status: () => live<Status>("status"),
  connect: (returnTo: "demo" | "household" = "demo") => live<{ authorizationUrl: string }>("connect", { returnTo }),
  disconnect: () => live<void>("disconnect", {}),
  addresses: (server: Server, page = 1) => live<{ addresses: Address[]; hasMore: boolean }>("addresses", { server, page }),
  search: (server: Server, query: string, addressId: string) => live<LiveSearch>("search", { server, query, addressId }),
  capabilities: (server: SwiggyServer) => live<Capabilities>("capabilities", { server }),
  providerCart: (server: Server, addressId?: string) => live<ProviderCart>("cart", { server, addressId }),
  dineoutSearch: (query: string, position: Coordinates) => live<{ source: string; items: DiningPlace[] }>("dineout/search", { query, ...position }),
  dineoutDetails: (restaurantId: string) => live<DiningDetails>("dineout/details", { restaurantId }),
  dineoutSlots: (restaurantId: string, date: string) => live<{ slots: DiningSlot[] }>("dineout/slots", { restaurantId, date }),
  scenesDiscover: (position: Coordinates) => live<SceneDiscovery>("scenes/discover", position),
  scenesCollection: (collectionId: string) => live<SceneDiscovery>("scenes/collection", { collectionId }),
  scenesDetails: (eventId: string) => live<SceneEvent & { address: string }>("scenes/details", { eventId }),
  scenesShows: (eventId: string) => live<{ shows: SceneShow[] }>("scenes/shows", { eventId })
};

export type RehearsalScenario = "SUCCESS" | "PRICE_CHANGED" | "ADDRESS_CHANGED" | "PARTIAL"
  | "TIMEOUT_RECOVERABLE" | "TIMEOUT_UNKNOWN" | "CASH_UNAVAILABLE";
export type RehearsalQuote = {
  quoteId: string; version: string; server: Server; scenario: RehearsalScenario;
  expiresAt: string; merchant: string; address: string; paymentMethod: "CASH";
  items: Array<{ name: string; quantity: number; variant: string; store: string; linePaise: number }>;
  fees: Array<{ label: string; amountPaise: number }>; totalPaise: number;
};
export type RehearsalAttempt = {
  quoteId: string; state: "OPEN" | "SUBMITTING" | "CONFIRMED" | "PARTIAL" | "UNKNOWN" | "REVIEW_REQUIRED" | "FAILED";
  detail: string; orders: Array<{ reference: string; store: string; state: "CONFIRMED" | "FAILED" | "UNKNOWN" }>;
  canReconcile: boolean; simulated: true;
};
const rehearsal = <T>(householdId: string, path: string, data?: unknown) =>
  request<T>(`/api/integrations/swiggy/checkout/${path}`, data, { ...accountScope, householdId });
export const checkoutApi = {
  status: (householdId: string) =>
    rehearsal<{ available: boolean; mode: "rehearsal"; livePlacementAvailable: false }>(householdId, "status"),
  quote: (householdId: string, server: Server, scenario: RehearsalScenario) =>
    rehearsal<RehearsalQuote>(householdId, "quote", { server, scenario }),
  confirm: (householdId: string, quoteId: string, version: string, idempotencyKey: string) =>
    rehearsal<RehearsalAttempt>(householdId, "confirm", { quoteId, version, confirmed: true, idempotencyKey }),
  attempt: (householdId: string, quoteId: string) =>
    rehearsal<RehearsalAttempt>(householdId, `attempts/${encodeURIComponent(quoteId)}`),
  reconcile: (householdId: string, quoteId: string) =>
    rehearsal<RehearsalAttempt>(householdId, "reconcile", { quoteId })
};

export type ProviderCart = {
  source: string; merchant: string; totalPaise: number | null;
  items: Array<{ name: string; quantity: number; variant: string; available: boolean | null }>;
};
export type SwiggyServer = Server | "dineout" | "scenes";
export type Coordinates = { latitude: number; longitude: number };
export type DiningPlace = { id: string; name: string; cuisines: string[]; locality: string; costForTwo: string; rating: string };
export type DiningDetails = DiningPlace & { address: string; timings: string; description: string; amenities: string[] };
export type DiningSlot = {
  date: string; time: string; meal: string; available: boolean;
  offers: Array<{ title: string; displayFee: string; isFree: boolean | null }>;
};
export type SceneEvent = { id: string; name: string; venue: string; area: string; date: string; price: string };
export type SceneDiscovery = { source: string; events: SceneEvent[]; collections: Array<{ id: string; label: string }> };
export type SceneShow = { time: string; availableSeats: number | null; ticketTitles: string[] };

export type AccountPreferences = { vegetarian: boolean; excludedAllergens: string[]; maxPrepMinutes: number | null };
export type AccountUser = { id: string; email: string; displayName: string; emailVerified: boolean };
export type Household = { id: string; name: string; role: "OWNER" | "MANAGER" | "MEMBER" };
export type AccountSession = {
  enabled: boolean; emailVerificationRequired: boolean; emailDeliveryEnabled: boolean;
  user: AccountUser | null; households: Household[]; activeHouseholdId: string | null;
};
export type HouseholdMember = { userId: string; displayName: string; role: Household["role"] };
export type Invitation = { token: string; email: string; expiresAt: string };
export type GroupMember = { userId: string; displayName: string };
export type BillBreakdown = { subtotalPaise: number; taxPaise: number; deliveryPaise: number; discountPaise: number };
export type ItemShareInput = { name: string; amountPaise: number; members: Array<{ userId: string; weight: number }> };
export type GroupMealPreference = AccountPreferences & GroupMember;
export type GroupSettlement = BillBreakdown & { totalPaise: number;
  shares: Array<Split["shares"][number] & { userId: string;
    itemPaise: number | null; taxPaise: number | null; deliveryPaise: number | null; discountPaise: number | null }>;
  items: Array<{ name: string; amountPaise: number; members: Array<{ userId: string; name: string; weight: number; owedPaise: number }> }>;
  settlements: Array<Split["settlements"][number] & { payerId: string; payeeId: string }>;
};
export type SharedGroup = { id: string; name: string; createdAt: string; members: GroupMember[]; latestSettlement: GroupSettlement | null; mealPreferences: GroupMealPreference[] };
export type GroupShareInput = { userId: string; weight: number; paidPaise: number };

const account = <T>(path: string, data?: unknown) => request<T>(`/api/account/${path}`, data, accountScope);
const households = <T>(path: string, data?: unknown) => request<T>(`/api/households${path}`, data, accountScope);
const idSegment = (value: string) => `/${encodeURIComponent(value)}`;

export const accountApi = {
  session: () => account<AccountSession>("session"),
  register: (input: { email: string; password: string; displayName: string }) => account<AccountSession>("register", input),
  login: (input: { email: string; password: string }) => account<AccountSession>("login", input),
  logout: () => account<AccountSession>("logout", {}),
  requestEmailVerification: () => account<{ accepted: boolean }>("email-verification/request", {}),
  completeEmailVerification: (token: string) => account<AccountSession>("email-verification/complete", { token }),
  requestPasswordRecovery: (email: string) => account<{ accepted: boolean }>("password-recovery/request", { email }),
  completePasswordRecovery: (token: string, password: string) => account<AccountSession>("password-recovery/complete", { token, password }),
  preferences: () => account<AccountPreferences>("preferences"),
  savePreferences: (input: AccountPreferences) => account<AccountPreferences>("preferences", input),
  export: () => account<{ user: AccountUser; preferences: AccountPreferences; households: Household[] }>("export"),
  createHousehold: (name: string) => households<AccountSession>("", { name }),
  activate: (id: string) => households<AccountSession>(`${idSegment(id)}/activate`, {}),
  members: (id: string) => households<HouseholdMember[]>(`${idSegment(id)}/members`),
  invite: (id: string, email: string) => households<Invitation>(`${idSegment(id)}/invitations`, { email }),
  accept: (token: string) => households<AccountSession>("/invitations/accept", { token }),
  groups: (id: string) => households<SharedGroup[]>(`${idSegment(id)}/groups`),
  group: (id: string, groupId: string) => households<SharedGroup>(`${idSegment(id)}/groups${idSegment(groupId)}`),
  createGroup: (id: string, name: string) => households<SharedGroup>(`${idSegment(id)}/groups`, { name }),
  renameGroup: (id: string, groupId: string, name: string) => households<SharedGroup>(`${idSegment(id)}/groups${idSegment(groupId)}/rename`, { name }),
  settle: (id: string, groupId: string, totalPaise: number, members: GroupShareInput[], breakdown?: BillBreakdown, items?: ItemShareInput[]) =>
    households<SharedGroup>(`${idSegment(id)}/groups${idSegment(groupId)}/settle`, { totalPaise, members, ...breakdown, items }),
  saveGroupPreferences: (id: string, groupId: string, input: AccountPreferences) =>
    households<SharedGroup>(`${idSegment(id)}/groups${idSegment(groupId)}/preferences`, input),
  removeGroupPreferences: (id: string, groupId: string) =>
    households<SharedGroup>(`${idSegment(id)}/groups${idSegment(groupId)}/preferences/remove`, {})
};

export function paise(value: string) {
  const normalized = value.trim();
  if (!/^\d{1,7}(\.\d{1,2})?$/.test(normalized)) throw new Error("Enter a valid amount in rupees with up to two decimal places.");
  const [rupees, fraction = ""] = normalized.split(".");
  return Number(rupees) * 100 + Number(fraction.padEnd(2, "0"));
}

export function budgetPaise(value: string) {
  const amount = paise(value);
  if (amount < 1 || amount > 10000000) throw new Error("Enter a total from ₹0.01 to ₹1,00,000.");
  return amount;
}

const currency = (digits: number) => new Intl.NumberFormat("en-IN", { style: "currency", currency: "INR", maximumFractionDigits: digits, minimumFractionDigits: digits });
const whole = currency(0);
const fraction = currency(2);
export const money = (value: number) => (value % 100 === 0 ? whole : fraction).format(value / 100);
export const units = (unit: Unit) => ({ G: "g", ML: "mL", EACH: "each" })[unit];
export const title = (value: string) => value.charAt(0).toUpperCase() + value.slice(1).replaceAll("_", " ");
export function daysUntil(date: string) {
  const now = new Date();
  const today = Date.UTC(now.getFullYear(), now.getMonth(), now.getDate());
  return Math.round((new Date(date + "T00:00:00Z").getTime() - today) / 86400000);
}
