import { lazy, Suspense, useRef, useState, type FormEvent, type ReactNode } from "react";
import { Link, useNavigate, useSearchParams } from "react-router-dom";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import {
  ArrowRight, CheckCircle2, Clock3, Download, Info, LockKeyhole, Package, Plug, Plus, RotateCcw,
  Search, Send, ShieldCheck, ShoppingBasket, ShoppingCart, Sparkles, Users, X
} from "lucide-react";
import { api as baseApi, ApiError, budgetPaise, money, paise, title, units, type Address, type AssistantReply, type Plan, type PlanRequest, type SwiggyServer } from "./api";
import { PlanDetails } from "./planning";
import { useWorkspace } from "./workspace";
import { CardHeading, Empty, Feedback, PageHeading, Submit, useInvalidate, useOnline, values } from "./ui";

const LiveDining = lazy(() => import("./liveDiscovery").then(module => ({ default: module.LiveDining })));
const LiveScenes = lazy(() => import("./liveDiscovery").then(module => ({ default: module.LiveScenes })));

const prompts = [
  "Plan seven days of vegetarian meals for two people under ₹2,000.",
  "What in my pantry expires soon?",
  "Show my household spending."
];

type Message = { author: "you" | "assistant"; text: string; plan?: Plan | null; intent?: string; mode?: AssistantReply["mode"]; planInput?: PlanRequest | null };
export function AssistantView() {
  const { api, key, root, mode } = useWorkspace();
  const household = mode === "household";
  const client = useQueryClient();
  const historyKey = [...key, "assistant-history"];
  const assistantStatus = useQuery({ queryKey: [...key, "assistant-status"], queryFn: api.assistantStatus, enabled: household });
  const [messages, setMessages] = useState<Message[]>([]);
  const [message, setMessage] = useState("");
  const [pendingPlan, setPendingPlan] = useState<string>();
  const [useModel, setUseModel] = useState(false);
  const [saveHistory, setSaveHistory] = useState(false);
  const [historyOpen, showHistory] = useState(false);
  const [confirmDeletion, setConfirmDeletion] = useState(false);
  const history = useQuery({ queryKey: historyKey, queryFn: api.assistantHistory, enabled: household && historyOpen });
  const clear = useMutation({
    mutationFn: api.clearAssistantHistory,
    onSuccess: () => {
      client.setQueryData(historyKey, []);
      setConfirmDeletion(false);
      void client.invalidateQueries({ queryKey: historyKey });
    }
  });
  const invalidate = useInvalidate();
  const savePlan = useMutation({
    mutationFn: ({ input }: { input: PlanRequest; index: number }) => api.generatePlan(input),
    onSuccess: (plan, { index }) => {
      setMessages(previous => previous.map((entry, position) => position === index ? { ...entry, plan, planInput: null } : entry));
      invalidate();
    }
  });
  const response = useMutation({
    mutationFn: (input: { prompt: string; useModel: boolean; saveHistory: boolean }) => api.assistant(input.prompt, input.useModel, input.saveHistory),
    onSuccess: (result, input) => {
      setMessages(previous => [...previous, { author: "assistant", text: result.reply, mode: result.mode, plan: result.plan, planInput: result.planInput, intent: result.intent }]);
      setPendingPlan(result.needsClarification && result.intent === "MEAL_PLAN" ? input.prompt : undefined);
      if (result.plan) invalidate();
      if (input.saveHistory) void client.invalidateQueries({ queryKey: historyKey });
    }
  });
  function send(text: string) {
    const trimmed = text.trim();
    if (!trimmed || response.isPending) return;
    setMessages(previous => [...previous, { author: "you", text: trimmed }]);
    setMessage("");
    const model = Boolean(assistantStatus.data?.modelAvailable && useModel);
    const isPlanFollowUp = !model && pendingPlan
      && /(?:₹|\b(?:days?|people|servings?|minutes?|rupees?|budget|vegetarian)\b)/i.test(trimmed)
      && !/\b(?:pantry|expire|spend|shopping|order|buy)\b/i.test(trimmed);
    const prompt = isPlanFollowUp ? `Plan meals. ${trimmed} ${pendingPlan}`.slice(0, 400) : trimmed;
    response.mutate({ prompt, useModel: model, saveHistory });
    setUseModel(false);
    setSaveHistory(false);
  }
  const modelProvider = assistantStatus.data?.provider;
  const modelConsent = modelProvider === "ollama" ? "Use the configured local model for this message"
    : modelProvider === "openai" ? "Send this message to OpenAI" : "Send this message to the configured model provider";
  return <>
    <PageHeading title="AI assistant" description={household ? "Ask about your household’s pantry, meals and recorded spending." : "Ask about your pantry, a meal plan, or your demo household’s spending."}
      action={messages.length > 0 && <button className="button secondary" type="button" disabled={response.isPending || savePlan.isPending} onClick={() => {
        savePlan.reset(); setMessages([]); setPendingPlan(undefined); setMessage(""); response.reset();
      }}>Clear conversation</button>} />
    <section className="card assistant-card">
      <div role="log" aria-label="Assistant conversation" className="conversation">
        {messages.length === 0 && <div className="assistant-start">
          <span className="feature-icon orange"><Sparkles size={28} /></span><h2>What are we planning?</h2>
          <p>Start with one of these requests or describe what your household needs.</p>
          <div className="suggestions">{prompts.map(prompt => <Submit key={prompt} secondary onClick={() => send(prompt)}>{prompt} <ArrowRight size={15} /></Submit>)}</div>
        </div>}
        {messages.map((entry, index) => <article className={`message message-${entry.author}`} key={index}>
          <small>{entry.author === "you" ? "You" : entry.mode === "model" ? "IntelliCart · Model-assisted" : "IntelliCart"}</small><p>{entry.text}</p>
          {entry.plan && <PlanDetails plan={entry.plan} shoppingEnabled={!entry.planInput} />}
          {household && entry.planInput && <div className="submit-row">
            <Submit onClick={() => savePlan.mutate({ input: entry.planInput!, index })} busy={savePlan.isPending}>Save household plan</Submit>
            <small>Save this preview to use its shopping list.</small>
          </div>}
          {entry.intent === "PANTRY_STATUS" && <Link className="text-link" to={`${root}/pantry`}>Open pantry <ArrowRight size={15} /></Link>}
          {entry.intent === "CART_REVIEW" && <Link className="text-link" to={`${root}/cart`}>Open cart review <ArrowRight size={15} /></Link>}
          {entry.intent === "BUDGET_STATUS" && <Link className="text-link" to={`${root}/analytics`}>Open analytics <ArrowRight size={15} /></Link>}
        </article>)}
        <Feedback busy={response.isPending} error={response.error || savePlan.error} />
      </div>
      <form className="stack" onSubmit={event => { event.preventDefault(); send(message); }}>
        <div className="assistant-form">
          <label className="sr-only" htmlFor="assistant-message">Your message</label>
          <input id="assistant-message" value={message} onChange={event => setMessage(event.target.value)} placeholder="Ask IntelliCart…" maxLength={400} required />
          <Submit disabled={!message.trim()} busy={response.isPending}><Send size={17} /> Send</Submit>
        </div>
        {household && <div className="assistant-options">
          {assistantStatus.data?.modelAvailable && <label className="check-label"><input type="checkbox" checked={useModel}
            onChange={event => setUseModel(event.target.checked)} /> {modelConsent}</label>}
          <label className="check-label"><input type="checkbox" checked={saveHistory} onChange={event => setSaveHistory(event.target.checked)} /> Save this exchange to my history</label>
        </div>}
      </form>
      <p className="form-foot">{household
        ? "Rules-based replies are available by default. Saved exchanges stay private to your account in this household for up to 30 days."
        : "Demo assistant with rule-based intent recognition. This conversation clears when you leave the page."}</p>
    </section>
    {household && <section className="card page-card stack">
      <div className="list-toolbar"><CardHeading title="Saved assistant history" />
        <button className="button secondary" type="button" aria-expanded={historyOpen}
          onClick={() => { showHistory(flag => !flag); setConfirmDeletion(false); }}>{historyOpen ? "Hide history" : "Show history"}</button>
      </div>
      {historyOpen && <>
        <Feedback busy={history.isPending} error={history.error || clear.error} />
        {history.data && (history.data.length ? <>
          <ul className="line-items assistant-history">{history.data.map(exchange => <li key={exchange.id}>
            <div><strong>{exchange.message}</strong><small>{new Date(exchange.createdAt).toLocaleString("en-IN")}</small><p>{exchange.reply.reply}</p></div>
          </li>)}</ul>
          <div className="submit-row">{confirmDeletion ? <>
            <Submit busy={clear.isPending} onClick={() => clear.mutate()}>Delete saved history</Submit>
            <button className="button secondary" type="button" onClick={() => setConfirmDeletion(false)}>Cancel</button>
          </> : <button className="button secondary" type="button" onClick={() => setConfirmDeletion(true)}>Clear saved history</button>}</div>
        </> : <Empty>No exchanges saved.</Empty>)}
      </>}
    </section>}
  </>;
}

export function GroceryView() {
  const { api, key, root } = useWorkspace();
  const query = useQuery({ queryKey: [...key, "catalog"], queryFn: api.catalog });
  const dashboard = useQuery({ queryKey: [...key, "dashboard"], queryFn: api.dashboard });
  const navigate = useNavigate();
  const invalidate = useInvalidate();
  const [search, setSearch] = useState("");
  const [category, setCategory] = useState("");
  const [selected, select] = useState<Record<string, number>>({});
  const review = useMutation({
    mutationFn: () => api.review(dashboard.data?.budgetPaise ?? 200000, Object.entries(selected)
      .filter(([, quantity]) => quantity > 0).map(([productId, quantity]) => ({ productId, quantity }))),
    onSuccess: () => { invalidate(); navigate(`${root}/cart`); }
  });
  const products = query.data ?? [];
  const categories = [...new Set(products.map(item => item.category))];
  const visible = products.filter(item => (!category || item.category === category)
    && (item.name + " " + item.ingredient).toLowerCase().includes(search.trim().toLowerCase()));
  const count = Object.values(selected).reduce((total, quantity) => total + quantity, 0);
  const subtotal = products.reduce((total, pack) => total + (selected[pack.id] || 0) * pack.pricePaise, 0);
  return <>
    <PageHeading title="Grocery discovery" description="Browse the synthetic grocery catalog and select packs for a simulated cart."
      action={<Link className="button secondary" to={`${root}/integration`}><Plug size={17} /> Live discovery</Link>} />
    <section className="card page-card stack">
      <div className="list-toolbar">
        <label className="search-field"><Search size={17} /><input aria-label="Search groceries" type="search" placeholder="Search groceries" value={search} onChange={event => setSearch(event.target.value)} /></label>
        <label className="filter-label">Category <select value={category} onChange={event => setCategory(event.target.value)}>
          <option value="">All categories</option>{categories.map(item => <option key={item} value={item}>{title(item.toLowerCase())}</option>)}
        </select></label>
      </div>
      <Feedback busy={query.isPending} error={query.error || review.error} />
      {query.isSuccess && (visible.length ? <div className="catalog-grid">{visible.map(item => <article className="catalog-item" key={item.id}>
        <span className="feature-icon orange"><Package size={20} /></span><h2>{item.name}</h2><p>{item.quantity} {units(item.unit)} per pack</p>
        <div><strong>{money(item.pricePaise)}</strong><label className="compact-quantity"><span className="sr-only">Packs of {item.name}</span><input type="number" min="0" max="40" value={selected[item.id] ?? 0}
          onChange={event => select(previous => ({ ...previous, [item.id]: Math.min(40, Math.max(0, Math.floor(Number(event.target.value)))) }))} /></label></div>
      </article>)}</div> : <Empty>No products match your search.</Empty>)}
    </section>
    {count > 0 && <section className="card page-card cart-strip">
      <div><ShoppingBasket size={22} /><span><strong>{count} selected {count === 1 ? "pack" : "packs"}</strong><small>{money(subtotal)} before delivery</small></span></div>
      <Submit onClick={() => review.mutate()} busy={review.isPending}><ShoppingCart size={17} /> Prepare selected cart</Submit>
    </section>}
  </>;
}

export function RestaurantView() {
  const { api, key, root } = useWorkspace();
  const [search, setSearch] = useState("");
  const query = useQuery({ queryKey: [...key, "restaurants"], queryFn: api.restaurants });
  const restaurants = query.data?.filter(item => (item.name + " " + item.cuisine).toLowerCase().includes(search.trim().toLowerCase()));
  return <>
    <PageHeading title="Restaurant discovery" description="Explore sample restaurants and delivery estimates in demo mode."
      action={<Link className="button secondary" to={`${root}/integration`}><Plug size={17} /> Live discovery</Link>} />
    <section className="card page-card stack">
      <label className="search-field"><Search size={17} /><input aria-label="Search restaurants" type="search" placeholder="Search name or cuisine" value={search} onChange={event => setSearch(event.target.value)} /></label>
      <Feedback busy={query.isPending} error={query.error} />
      {restaurants && (restaurants.length ? <div className="catalog-grid">{restaurants.map(item => <article className="catalog-item" key={item.id}>
        <h2>{item.name}</h2><p>{item.cuisine}</p><p>{item.description}</p>
        <div><strong>From {money(item.pricePaise)}</strong><small><Clock3 size={15} /> {item.deliveryMinutes} min</small></div>
      </article>)}</div> : <Empty>No sample restaurants match your search.</Empty>)}
    </section>
  </>;
}

const seededMembers = [
  { id: 1, name: "Asha", paid: "900", weight: 1 },
  { id: 2, name: "Ravi", paid: "0", weight: 1 },
  { id: 3, name: "Meera", paid: "0", weight: 1 }
];
type MemberForm = typeof seededMembers[number];
export function GroupView() {
  const api = baseApi;
  const [members, setMembers] = useState(seededMembers);
  const [error, setError] = useState<Error>();
  const [unequal, setUnequal] = useState(false);
  const nextId = useRef(4);
  const split = useMutation({ mutationFn: (input: Parameters<typeof api.split>) => api.split(...input) });
  function update(id: number, patch: Partial<MemberForm>) {
    setMembers(previous => previous.map(member => member.id === id ? { ...member, ...patch } : member));
  }
  function calculate(event: FormEvent<HTMLFormElement>) {
    const data = values(event);
    setError(undefined);
    try {
      const total = budgetPaise(String(data.get("total")));
      const participants = members.map(member => ({ name: member.name.trim(), paidPaise: paise(member.paid), weight: unequal ? member.weight : 1 }));
      if (participants.reduce((sum, member) => sum + member.paidPaise, 0) !== total) throw new Error("The amounts paid must add up to the total bill.");
      split.mutate([total, participants]);
    } catch (problem) { setError(problem as Error); }
  }
  return <>
    <PageHeading title="Group orders" description="Calculate everyone’s share and see who should repay whom after a shared meal." />
    <div className="split-grid">
      <section className="card page-card stack">
        <CardHeading title="Shared meal expenses" description="Include delivery fees and subtract discounts in the final bill." />
        <form className="stack" onSubmit={calculate}>
          <div className="form-grid">
            <label>Total bill (₹)<input type="text" inputMode="decimal" name="total" defaultValue="900" required /></label>
            <label>Split method<select value={unequal ? "weighted" : "equal"} onChange={event => setUnequal(event.target.value === "weighted")}><option value="equal">Equal shares</option><option value="weighted">Weighted shares</option></select></label>
          </div>
          {members.map((member, index) => <div className={`member-row ${unequal ? "weighted" : ""}`} key={member.id}>
            <label>Member {index + 1}<input value={member.name} onChange={event => update(member.id, { name: event.target.value })} maxLength={45} required /></label>
            <label>Paid (₹)<input type="text" inputMode="decimal" value={member.paid} onChange={event => update(member.id, { paid: event.target.value })} required /></label>
            {unequal && <label>Weight<input type="number" min="1" max="100" value={member.weight} onChange={event => update(member.id, { weight: Number(event.target.value) })} required /></label>}
            <button type="button" className="icon-button" aria-label={`Remove member ${index + 1}`} disabled={members.length <= 2} onClick={() => setMembers(previous => previous.filter(item => item.id !== member.id))}><X size={18} /></button>
          </div>)}
          <div className="submit-row">
            <button type="button" className="button secondary" disabled={members.length >= 10} onClick={() => {
              const id = nextId.current++;
              setMembers(previous => [...previous, { id, name: "", paid: "0", weight: 1 }]);
            }}><Plus size={17} /> Add member</button>
            <Submit busy={split.isPending}><Users size={17} /> Calculate settlement</Submit>
          </div>
        </form>
        <Feedback error={error || split.error} />
      </section>
      <section className="card page-card stack">
        <CardHeading title="Expense settlement" description="Suggested repayments between your group members" />
        {split.data ? <>
          <ul className="line-items">{split.data.shares.map(member => <li key={member.name}><div><strong>{member.name}</strong><small>Paid {money(member.paidPaise)}</small></div><strong>Owes {money(member.owedPaise)}</strong></li>)}</ul>
          {split.data.settlements.length ? <ul className="line-items">{split.data.settlements.map((settlement, index) => <li key={index}><span>{settlement.from} → {settlement.to}</span><strong>{money(settlement.amountPaise)}</strong></li>)}</ul> : <div className="status-box status-success"><CheckCircle2 size={19} /> All shares are settled.</div>}
        </> : <Empty>Enter your participants and calculate their shares.</Empty>}
      </section>
    </div>
  </>;
}

export function SettingsView() {
  const api = baseApi;
  const client = useQueryClient();
  const dashboard = useQuery({ queryKey: ["demo", "dashboard"], queryFn: api.dashboard });
  const [confirm, setConfirm] = useState(false);
  const [exportReady, setExportReady] = useState(false);
  const reset = useMutation({ mutationFn: api.reset, onSuccess: result => {
    client.setQueryData(["demo", "dashboard"], result);
    client.invalidateQueries({ queryKey: ["demo"] });
    setConfirm(false);
  } });
  const download = useMutation({
    mutationFn: async () => {
      const payload = await api.exportDemo();
      const blob = new Blob([JSON.stringify(payload, null, 2)], { type: "application/json" });
      const url = URL.createObjectURL(blob);
      const link = document.createElement("a");
      link.href = url;
      link.download = "intellicart-demo.json";
      link.click();
      setTimeout(() => URL.revokeObjectURL(url), 1000);
      setExportReady(true);
    }
  });
  return <>
    <PageHeading title="Settings and privacy" description="Review your demo workspace and manage its data." />
    <div className="split-grid">
      <section className="card page-card stack">
        <CardHeading title="Demo household" />
        <Feedback busy={dashboard.isPending} error={dashboard.error} />
        {dashboard.data && <dl className="summary"><div><dt>Workspace</dt><dd>{dashboard.data.householdName}</dd></div><div><dt>Household members</dt><dd>{dashboard.data.memberCount}</dd></div></dl>}
        <Link to="/app/integration" className="text-link"><Plug size={17} /> Manage Swiggy connection <ArrowRight size={16} /></Link>
      </section>
      <section className="card page-card stack">
        <CardHeading title="Demo data" description="Export your current synthetic workspace or restore its seed data." />
        <Submit onClick={() => download.mutate()} busy={download.isPending} secondary><Download size={18} /> Export demo data</Submit>
        {exportReady && <span role="status">Your export is ready.</span>}
        <Feedback error={download.error || reset.error} />
        {confirm ? <>
          <p>Reset demo changes to the sample household?</p>
          <div className="submit-row"><Submit onClick={() => reset.mutate()} busy={reset.isPending}><RotateCcw size={17} /> Confirm demo reset</Submit><button type="button" className="button secondary" onClick={() => setConfirm(false)}>Cancel</button></div>
        </> : <button type="button" className="button secondary" onClick={() => setConfirm(true)}><RotateCcw size={17} /> Reset demo</button>}
        {reset.isSuccess && <span className="status-box status-success" role="status"><CheckCircle2 size={17} /> Demo workspace reset.</span>}
      </section>
    </div>
  </>;
}

function SwiggyBrand({ server }: { server: SwiggyServer }) {
  return <span className="swiggy-brand"><img src={`/swiggy/${server === "scenes" ? "food" : server}.jpg`} alt="" width={32} height={32} /><strong>Powered by Swiggy</strong></span>;
}

export function IntegrationView() {
  const api = baseApi;
  const { mode, root, key } = useWorkspace();
  const online = useOnline();
  const statusKey = ["integrations", ...key, "swiggy"];
  const client = useQueryClient();
  const [params] = useSearchParams();
  const status = useQuery({ queryKey: statusKey, queryFn: api.status });
  const [server, setServer] = useState<SwiggyServer>("instamart");
  const [address, setAddress] = useState("");
  const [items, setItems] = useState<Address[]>([]);
  const [page, setPage] = useState(0);
  const [more, setMore] = useState(false);
  const connect = useMutation({ mutationFn: () => api.connect(mode), onSuccess: result => {
    const url = new URL(result.authorizationUrl);
    if (url.origin !== "https://mcp.swiggy.com" || url.pathname !== "/auth/authorize" || url.username || url.password) {
      throw new Error("The service returned an invalid Swiggy authorization URL.");
    }
    window.location.assign(url.href);
  } });
  const refreshStatus = (error: Error) => {
    if (error instanceof ApiError && error.status === 401) client.invalidateQueries({ queryKey: ["integrations"] });
  };
  const disconnect = useMutation({ mutationFn: api.disconnect, onSettled: () => {
    setItems([]); setAddress(""); setPage(0); setMore(false); search.reset(); capabilities.reset(); cart.reset();
    client.invalidateQueries({ queryKey: ["integrations"] });
  } });
  const capabilities = useMutation({ mutationFn: api.capabilities, onError: refreshStatus });
  const addresses = useMutation({
    mutationFn: (next: number) => api.addresses(server === "food" ? "food" : "instamart", next),
    onError: refreshStatus,
    onSuccess: (result, next) => {
      setItems(previous => next === 1 ? result.addresses : [...previous, ...result.addresses]);
      setPage(next);
      setMore(result.hasMore);
    }
  });
  const search = useMutation({ mutationFn: ({ term, id }: { term: string; id: string }) => api.search(server === "food" ? "food" : "instamart", term, id), onError: refreshStatus });
  const cart = useMutation({
    mutationFn: () => api.providerCart(server === "food" ? "food" : "instamart", server === "food" ? address : undefined),
    onError: refreshStatus
  });
  const delivery = server === "food" || server === "instamart";
  const callback = params.get("swiggy");
  return <>
    <PageHeading title="Integrations" description="Manage a read-only Swiggy connection for groceries, restaurants, dining and events." />
    <Feedback busy={status.isPending} error={status.error} />
    {status.data && <section className="card page-card stack">
      <CardHeading title="Swiggy MCP" description="Search with your Swiggy account and the address or city you choose." />
      {callback === "denied" && <div className="status-box status-warning" role="status"><Info size={18} /> Swiggy sign-in was declined.</div>}
      {callback === "error" && <div className="status-box status-error" role="alert"><Info size={18} /> Swiggy sign-in could not finish.</div>}
      {!status.data.enabled && <div className="status-box"><LockKeyhole size={19} /> Live discovery is disabled on this installation.</div>}
      {status.data.enabled && (status.data.connected ? <div className="submit-row"><span className="pill success"><CheckCircle2 size={15} /> Connected · Read-only</span><Submit secondary onClick={() => disconnect.mutate()} busy={disconnect.isPending}>Disconnect Swiggy</Submit></div>
        : <Submit onClick={() => connect.mutate()} busy={connect.isPending}><Plug size={17} /> Connect to Swiggy</Submit>)}
      <Feedback error={connect.error || disconnect.error} />
    </section>}
    {status.data?.enabled && status.data.connected && <section className="card page-card stack live-panel">
      <div className="list-toolbar"><CardHeading title="Live discovery" /><SwiggyBrand server={server} /></div>
      <div className="inline-form">
        <label>Swiggy service<select value={server} disabled={!online || disconnect.isPending || addresses.isPending || search.isPending || capabilities.isPending || cart.isPending} onChange={event => {
          setServer(event.target.value as SwiggyServer); setAddress(""); setItems([]); setPage(0); setMore(false);
          addresses.reset(); search.reset(); capabilities.reset(); cart.reset();
        }}><option value="instamart">Instamart</option><option value="food">Food</option><option value="dineout">Dineout</option><option value="scenes">Scenes</option></select></label>
        {delivery && <Submit secondary onClick={() => addresses.mutate(page + 1)} disabled={disconnect.isPending || (!!page && !more)} busy={addresses.isPending}>{page ? "Load more addresses" : "Load my addresses"}</Submit>}
        <Submit secondary onClick={() => capabilities.mutate(server)} disabled={disconnect.isPending} busy={capabilities.isPending}>Show tools</Submit>
      </div>
      <Feedback error={addresses.error || capabilities.error || search.error || cart.error} />
      {page > 0 && items.length === 0 && <Empty>No delivery addresses were returned by Swiggy.</Empty>}
      {capabilities.data && <div className="status-box"><Info size={18} /><span>{capabilities.data.tools.join(", ") || "No allowed tools were returned."}</span></div>}
      {online && !delivery && <Suspense fallback={<Feedback busy />}>
        {server === "dineout" ? <LiveDining onError={refreshStatus} /> : <LiveScenes onError={refreshStatus} />}
      </Suspense>}
      {!!items.length && <form className="inline-form" onSubmit={event => { const data = values(event); search.mutate({ id: address, term: String(data.get("query")).trim() }); }}>
        <label>Delivery address<select value={address} onChange={event => { setAddress(event.target.value); search.reset(); cart.reset(); }} required><option value="">Choose an address</option>{items.map(item => <option key={item.id} value={item.id}>{item.label}</option>)}</select></label>
        <label>{server === "food" ? "Find restaurants" : "Find groceries"}<input name="query" type="search" minLength={2} maxLength={120} required /></label>
        <Submit disabled={!address || disconnect.isPending} busy={search.isPending}><Search size={17} /> Search live</Submit>
      </form>}
      {delivery && <div className="submit-row">
        <Submit secondary onClick={() => cart.mutate()} busy={cart.isPending}
          disabled={disconnect.isPending || (server === "food" && !address)}><ShoppingCart size={17} /> Inspect current Swiggy cart</Submit>
        {server === "food" && !address && <small>Choose a delivery address to inspect the Food cart.</small>}
      </div>}
      {cart.data && <section className="stack live-tile">
        <CardHeading title={cart.data.merchant || "Current Swiggy cart"} description={cart.data.source} />
        {cart.data.items.length ? <ul className="record-list">{cart.data.items.map((item, index) =>
          <li key={`${item.name}-${index}`}><div><strong>{item.quantity} × {item.name}</strong>{item.variant && <p>{item.variant}</p>}</div>
            <span className={`pill ${item.available ? "success" : "quiet"}`}>{item.available === null ? "Availability unknown" : item.available ? "Available" : "Unavailable"}</span></li>
        )}</ul> : <Empty>The provider cart is empty.</Empty>}
        {cart.data.totalPaise !== null && <dl className="summary"><div><dt>Total from Swiggy</dt><dd>{money(cart.data.totalPaise)}</dd></div></dl>}
      </section>}
      {search.data && <LiveResults source={search.data.source}>
        {search.data.items.length ? <ul className="record-list">{search.data.items.map((item, index) => <li key={item.id ?? `${item.name}-${index}`}><div><strong>{item.name}</strong><p>{item.detail}</p></div><span className={`pill ${item.available ? "success" : "quiet"}`}>{item.available === null ? "Availability unknown" : item.available ? "Available" : "Unavailable"}</span></li>)}</ul> : <Empty>No results for this address and search.</Empty>}
      </LiveResults>}
    </section>}
    {mode === "household" && <section className="card page-card stack">
      <CardHeading title="Checkout rehearsal" description="Practise reviewing a quote, approving its exact details, and recovering a simulated outcome." />
      <div className="submit-row"><Link className="button secondary" to="/home/checkout-rehearsal">
        <ShoppingCart size={17} /> Open checkout rehearsal <ArrowRight size={17} />
      </Link></div>
    </section>}
    {status.data?.enabled === false && <section className="card page-card stack">
      <CardHeading title="Browse demo inventory" description="Try discovery with simulated prices and availability." />
      <div className="submit-row"><Link className="button secondary" to={`${root}/groceries`}><ShoppingBasket size={17} /> Grocery discovery</Link><Link className="button secondary" to={`${root}/restaurants`}>Restaurant discovery</Link></div>
    </section>}
  </>;
}

function LiveResults({ source, children }: { source: string; children: ReactNode }) {
  return <section className="stack"><CardHeading title="Live results" description={`Source: ${source}`} />{children}</section>;
}
