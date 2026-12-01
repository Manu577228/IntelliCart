import { useEffect, useRef, useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { ArrowLeft, CheckCircle2, CircleHelp, ClipboardCheck, Receipt, RotateCw, ShoppingCart } from "lucide-react";
import { Link } from "react-router-dom";
import { ApiError, checkoutApi, money, type RehearsalAttempt, type RehearsalQuote, type RehearsalScenario, type Server } from "./api";
import { CardHeading, Feedback, PageHeading, Submit } from "./ui";
import { useWorkspace } from "./workspace";

const scenarios: Array<{ value: RehearsalScenario; label: string }> = [
  { value: "SUCCESS", label: "Successful order" },
  { value: "PRICE_CHANGED", label: "Price changed after review" },
  { value: "ADDRESS_CHANGED", label: "Address changed after review" },
  { value: "PARTIAL", label: "Partial success across stores" },
  { value: "TIMEOUT_RECOVERABLE", label: "Timeout with a recoverable receipt" },
  { value: "TIMEOUT_UNKNOWN", label: "Timeout with an unresolved outcome" },
  { value: "CASH_UNAVAILABLE", label: "Cash on delivery unavailable" }
];
const states: Record<RehearsalAttempt["state"], { label: string; tone: string }> = {
  OPEN: { label: "Quote still open", tone: "warning" },
  SUBMITTING: { label: "Submission in progress", tone: "warning" },
  CONFIRMED: { label: "Simulated order confirmed", tone: "success" },
  PARTIAL: { label: "Some store orders confirmed", tone: "warning" },
  UNKNOWN: { label: "Outcome unknown", tone: "warning" },
  REVIEW_REQUIRED: { label: "A new review is required", tone: "warning" },
  FAILED: { label: "Simulated order failed", tone: "error" }
};

function lastAttempt(storageKey: string) {
  try {
    const id = sessionStorage.getItem(storageKey) || "";
    return /^[A-Za-z0-9_-]{1,80}$/.test(id) ? id : "";
  }
  catch { return ""; }
}

export function CheckoutRehearsalView() {
  const { key, householdId } = useWorkspace();
  const client = useQueryClient();
  const receiptKey = [...key, "checkout-rehearsal", "attempt"];
  const storageKey = `intellicart-checkout-attempt:${key.join(":")}`;
  const status = useQuery({
    enabled: Boolean(householdId),
    queryKey: [...key, "checkout-rehearsal", "status"],
    queryFn: () => checkoutApi.status(householdId!)
  });
  const [server, selectServer] = useState<Server>("food");
  const [scenario, selectScenario] = useState<RehearsalScenario>("SUCCESS");
  const [attemptId, setAttemptId] = useState(() => lastAttempt(storageKey));
  const [checked, setChecked] = useState(false);
  const [approved, setApproved] = useState(false);
  const dispatched = useRef(false);
  const idempotency = useRef<string | null>(null);

  const quoteRequest = useMutation({
    mutationFn: () => checkoutApi.quote(householdId!, server, scenario),
    onSuccess: () => { setChecked(false); setApproved(false); idempotency.current = null; }
  });
  const confirm = useMutation({
    retry: false,
    mutationFn: ({ quote, key }: { quote: RehearsalQuote; key: string }) => checkoutApi.confirm(householdId!, quote.quoteId, quote.version, key),
    onSuccess: outcome => client.setQueryData([...receiptKey, outcome.quoteId], outcome),
    onSettled: () => { dispatched.current = false; }
  });
  const receipt = useQuery({
    enabled: Boolean(status.data?.available && attemptId && !confirm.isPending),
    queryKey: [...receiptKey, attemptId],
    queryFn: () => checkoutApi.attempt(householdId!, attemptId)
  });
  const reconcile = useMutation({
    retry: false, mutationFn: (quoteId: string) => checkoutApi.reconcile(householdId!, quoteId),
    onSuccess: outcome => client.setQueryData([...receiptKey, outcome.quoteId], outcome)
  });

  const quote = quoteRequest.data;
  const [expiredQuote, setExpiredQuote] = useState<string>();
  useEffect(() => {
    if (!quote) return;
    const timeout = setTimeout(() => setExpiredQuote(quote.quoteId), Math.max(0, Date.parse(quote.expiresAt) - Date.now()));
    return () => clearTimeout(timeout);
  }, [quote]);
  const expired = Boolean(quote && (expiredQuote === quote.quoteId || Date.parse(quote.expiresAt) <= Date.now()));
  const attempted = Boolean(quote && attemptId === quote.quoteId);
  const busy = quoteRequest.isPending || confirm.isPending || reconcile.isPending;

  function clearQuote() {
    quoteRequest.reset();
    setChecked(false);
    setApproved(false);
    setExpiredQuote(undefined);
    idempotency.current = null;
  }

  function submit() {
    if (!quote || !approved || attempted || dispatched.current || Date.parse(quote.expiresAt) <= Date.now()) return;
    dispatched.current = true;
    idempotency.current ??= crypto.randomUUID();
    setAttemptId(quote.quoteId);
    try { sessionStorage.setItem(storageKey, quote.quoteId); } catch { /* The current screen still retains the reference. */ }
    confirm.mutate({ quote, key: idempotency.current });
  }

  return <>
    <PageHeading title="Checkout rehearsal" description="Review a checkout quote and follow its simulated result."
      action={<Link className="button secondary" to="/home/integration"><ArrowLeft size={16} /> Integrations</Link>} />
    <section className="card page-card stack">
      <div className="status-box" role="note"><CircleHelp size={19} /><div>
        <strong>Rehearsal fixtures</strong>
        <p>Prices, addresses, payments, store orders, and receipts are simulated. Live placement is disabled.</p>
      </div></div>
      <Feedback busy={status.isPending} error={status.error} />
      {status.data && !status.data.available && <p>Checkout rehearsal is unavailable for this session.</p>}
      {status.data?.available && <>
        <CardHeading title="Prepare a quote" description="Choose a service and an outcome to practise." />
        <form className="inline-form" onSubmit={event => {
          event.preventDefault();
          if (busy) return;
          clearQuote();
          quoteRequest.mutate();
        }}>
          <label>Provider service<select value={server} disabled={busy} onChange={event => {
            const next = event.target.value as Server;
            selectServer(next);
            if (next === "food" && scenario === "PARTIAL") selectScenario("SUCCESS");
            clearQuote();
          }}><option value="food">Swiggy Food</option><option value="instamart">Swiggy Instamart</option></select></label>
          <label>Rehearsal scenario<select value={scenario} disabled={busy} onChange={event => {
            selectScenario(event.target.value as RehearsalScenario);
            clearQuote();
          }}>
            {scenarios.filter(entry => entry.value !== "PARTIAL" || server === "instamart").map(entry =>
              <option key={entry.value} value={entry.value}>{entry.label}</option>)}
          </select></label>
          <Submit busy={quoteRequest.isPending} disabled={confirm.isPending || reconcile.isPending}><ClipboardCheck size={17} /> Prepare rehearsal quote</Submit>
        </form>
        <Feedback error={quoteRequest.error} />
      </>}
    </section>
    {quote && <section className="card page-card stack">
      <QuoteDetails quote={quote} />
      {expired && !attempted && <div className="status-box status-warning" role="status">This rehearsal quote expired. Prepare another quote before approval.</div>}
      {!attempted && !expired && (!approved ? <div className="stack">
        <label className="check-label"><input type="checkbox" checked={checked} onChange={event => setChecked(event.target.checked)} />
          I reviewed the items, total, address, and payment method
        </label>
        <div className="submit-row"><Submit disabled={!checked || busy} onClick={() => setApproved(true)}><ClipboardCheck size={17} /> Approve rehearsal quote</Submit></div>
      </div> : <div className="stack">
        <div className="status-box status-success" role="status"><CheckCircle2 size={18} /> The displayed quote is approved for rehearsal.</div>
        <div className="submit-row">
          <Submit disabled={busy} onClick={submit} busy={confirm.isPending}><ShoppingCart size={17} /> Submit rehearsal order</Submit>
          <button className="button secondary" type="button" disabled={busy} onClick={() => { setApproved(false); setChecked(false); }}>Clear approval</button>
        </div>
      </div>)}
    </section>}
    {attemptId && status.data?.available && <section className="card page-card stack">
      <CardHeading title="Rehearsal outcome" description={`Attempt reference ${attemptId}`} />
      <Feedback busy={confirm.isPending || receipt.isFetching || reconcile.isPending} error={reconcile.error || confirm.error} />
      {receipt.error && !receipt.data && (receipt.error instanceof ApiError && receipt.error.status === 404
        ? <p role="status">A receipt is not ready. Check the attempt status before taking another action.</p>
        : <Feedback error={receipt.error} />)}
      {receipt.data && <AttemptDetails attempt={receipt.data} />}
      <div className="submit-row">
        <Submit onClick={() => { void receipt.refetch(); }} disabled={confirm.isPending || reconcile.isPending}
          busy={receipt.isFetching} secondary><RotateCw size={17} /> Check attempt status</Submit>
        {receipt.data?.canReconcile && <Submit disabled={confirm.isPending || receipt.isFetching}
          onClick={() => reconcile.mutate(attemptId)} busy={reconcile.isPending}><Receipt size={17} /> Reconcile rehearsal</Submit>}
      </div>
    </section>}
  </>;
}

function QuoteDetails({ quote }: { quote: RehearsalQuote }) {
  return <>
    <CardHeading title="Review the rehearsal quote" description={`${quote.merchant} · Valid until ${new Date(quote.expiresAt).toLocaleString("en-IN")}`} />
    <div className="rehearsal-delivery">
      <div><h3>Selected delivery address</h3><address>{quote.address}</address></div>
      <div><h3>Payment method</h3><p>Cash on delivery</p></div>
    </div>
    <div className="table-scroll"><table>
      <thead><tr><th>Item</th><th>Quantity</th><th>Line total</th></tr></thead>
      <tbody>{quote.items.map((item, index) => <tr key={`${item.store}-${item.name}-${index}`}>
        <td><strong>{item.name}</strong><small className="rehearsal-item-detail">{[item.variant, item.store].filter(Boolean).join(" · ")}</small></td>
        <td>{item.quantity}</td><td>{money(item.linePaise)}</td>
      </tr>)}</tbody>
    </table></div>
    <dl className="summary">
      {quote.fees.map((fee, index) => <div key={`${fee.label}-${index}`}><dt>{fee.label}</dt><dd>{money(fee.amountPaise)}</dd></div>)}
      <div className="total"><dt>Payable total</dt><dd>{money(quote.totalPaise)}</dd></div>
    </dl>
  </>;
}

function AttemptDetails({ attempt }: { attempt: RehearsalAttempt }) {
  const status = states[attempt.state];
  return <>
    <div className={`status-box status-${status.tone}`} role="status"><div><strong>{status.label}</strong><p>{attempt.detail}</p></div></div>
    {attempt.orders.length > 0 && <div className="table-scroll"><table>
      <thead><tr><th>Store</th><th>Rehearsal receipt</th><th>Outcome</th></tr></thead>
      <tbody>{attempt.orders.map((order, index) => <tr key={`${order.store}-${order.reference}-${index}`}>
        <td>{order.store}</td><td>{order.reference}</td><td>{order.state === "CONFIRMED" ? "Confirmed" : order.state === "FAILED" ? "Failed" : "Unknown"}</td>
      </tr>)}</tbody>
    </table></div>}
  </>;
}
