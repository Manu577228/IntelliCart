import { useState, type FormEvent } from "react";
import { Link, useNavigate } from "react-router-dom";
import { useMutation, useQuery } from "@tanstack/react-query";
import {
  ArrowRight, CalendarDays, CheckCircle2, ChefHat, Clock3, IndianRupee, Leaf, Package,
  Plus, Search, ShieldCheck, ShoppingBasket, ShoppingCart, X
} from "lucide-react";
import { budgetPaise, money, title, units, type Need, type Pantry, type Plan, type PlanRequest, type Unit } from "./api";
import { CardHeading, Empty, expiry, Feedback, LineItems, MealPhoto, PageHeading, Submit, useInvalidate, values } from "./ui";
import { useWorkspace, useWorkspacePreferences } from "./workspace";

export function PantryView() {
  const { api, key } = useWorkspace();
  const query = useQuery({ queryKey: [...key, "pantry"], queryFn: api.pantry });
  const invalidate = useInvalidate();
  const forecast = useQuery({ queryKey: [...key, "forecast"], queryFn: api.forecast });
  const [adding, setAdding] = useState(false);
  const [selected, setSelected] = useState<Pantry | null>(null);
  const [filter, setFilter] = useState("");
  const add = useMutation({ mutationFn: api.addPantry, onSuccess: () => { setAdding(false); invalidate(); } });
  const adjust = useMutation({
    mutationFn: ({ id, delta }: { id: string; delta: number }) => api.adjustPantry(id, delta),
    onSuccess: () => { setSelected(null); invalidate(); }
  });
  const items = query.data?.filter(item => item.name.toLowerCase().includes(filter.trim().toLowerCase())) || [];
  function addItem(event: FormEvent<HTMLFormElement>) {
    const data = values(event);
    add.mutate({
      name: String(data.get("name")).trim(),
      quantity: Number(data.get("quantity")),
      unit: String(data.get("unit")) as Unit,
      expiresOn: String(data.get("expiresOn")) || null,
      lowStockThreshold: Number(data.get("threshold"))
    });
  }
  return <>
    <PageHeading title="Smart pantry" description="Check what’s on hand, log what you use, and plan around expiry dates."
      action={<button className="button primary" type="button" onClick={() => { setAdding(value => !value); setSelected(null); add.reset(); }}>
        {adding ? <X size={17} /> : <Plus size={17} />}{adding ? "Close form" : "Add pantry item"}</button>} />
    {adding && <section className="card page-card stack">
      <CardHeading title="Add an ingredient" />
      <form className="form-grid" onSubmit={addItem}>
        <label>Ingredient name<input name="name" maxLength={60} required autoFocus /></label>
        <label>Quantity<input name="quantity" type="number" min="1" max="20000" required /></label>
        <label>Unit<select name="unit"><option value="G">Grams</option><option value="ML">Millilitres</option><option value="EACH">Each</option></select></label>
        <label>Expiry date<input name="expiresOn" type="date" /></label>
        <label>Low-stock threshold<input name="threshold" type="number" min="0" max="20000" defaultValue="0" required /></label>
        <div className="form-action"><Submit busy={add.isPending}><Plus size={17} /> Save ingredient</Submit></div>
      </form>
      <Feedback error={add.error} />
    </section>}
    {selected && <section className="card page-card stack">
      <CardHeading title={`Adjust ${selected.name}`} description={`On hand: ${selected.quantity} ${units(selected.unit)}`} />
      <form className="inline-form" onSubmit={event => {
        const data = values(event);
        const sign = data.get("direction") === "use" ? -1 : 1;
        adjust.mutate({ id: selected.id, delta: sign * Number(data.get("quantity")) });
      }}>
        <label>Movement<select name="direction"><option value="use">Use ingredient</option><option value="add">Restock pantry</option></select></label>
        <label>Quantity ({units(selected.unit)})<input name="quantity" type="number" min="1" max="20000" required autoFocus /></label>
        <Submit busy={adjust.isPending}>Save adjustment</Submit>
        <button className="button secondary" type="button" onClick={() => setSelected(null)}>Cancel</button>
      </form>
      <Feedback error={adjust.error} />
    </section>}
    <Feedback busy={query.isPending} error={query.error} />
    {query.data && <section className="card page-card">
      <div className="list-toolbar"><CardHeading title="Pantry inventory" description={`${query.data.length} ingredients`} />
        <label className="search-field"><Search size={17} /><input type="search" aria-label="Search ingredients" value={filter} onChange={event => setFilter(event.target.value)} placeholder="Search ingredients" /></label>
      </div>
      {items.length ? <div className="table-scroll"><table>
        <thead><tr><th>Ingredient</th><th>Quantity</th><th>Expiry</th><th>Stock</th><th>Actions</th></tr></thead>
        <tbody>{items.map((item, index) => <tr key={item.id}>
          <td><span className="table-name"><span className={`ingredient-icon ${["orange", "green", "gold", "purple"][index % 4]}`}><Package size={17} /></span><strong>{item.name}</strong></span></td>
          <td>{item.quantity} {units(item.unit)}</td><td><span className={`pill ${expiry(item).className}`}>{expiry(item).label}</span></td>
          <td><span className={`pill ${item.quantity <= item.lowStockThreshold ? "warning" : "success"}`}>{item.quantity <= item.lowStockThreshold ? "Low stock" : "In stock"}</span></td>
          <td><button className="text-button" type="button" aria-label={`Adjust ${item.name}`} onClick={() => { setAdding(false); setSelected(item); adjust.reset(); }}>Adjust</button></td>
        </tr>)}</tbody>
      </table></div> : <Empty>{filter ? "No ingredients match that search." : "Your pantry is empty."}</Empty>}
    </section>}
    <section className="card page-card">
      <CardHeading title="Replenishment estimates" description="Based on recorded consumption over recent days." />
      <Feedback busy={forecast.isPending} error={forecast.error} />
      {forecast.data && (forecast.data.some(item => item.samples > 0) ? <ul className="line-items">{forecast.data.filter(item => item.samples > 0).map(item => <li key={item.ingredient + item.unit}>
        <div><strong>{title(item.ingredient)}</strong><small>{item.averagePerDay.toLocaleString("en-IN", { maximumFractionDigits: 1 })} {units(item.unit)} per day · {item.samples} {item.samples === 1 ? "sample" : "samples"}</small></div>
        <span className="pill quiet">{item.daysRemaining === null ? "More data needed" : `About ${item.daysRemaining.toLocaleString("en-IN", { maximumFractionDigits: 1 })} days · ${title(item.confidence.toLowerCase())} confidence`}</span>
      </li>)}</ul> : <Empty>Log the ingredients you use to see estimated days remaining.</Empty>)}
    </section>
  </>;
}

export function PlannerView() {
  const { api, key, mode } = useWorkspace();
  const preferences = useWorkspacePreferences();
  const query = useQuery({ queryKey: [...key, "plan"], queryFn: api.plan });
  const dashboard = useQuery({ queryKey: [...key, "dashboard"], queryFn: api.dashboard });
  const invalidate = useInvalidate();
  const [inputError, setInputError] = useState<Error>();
  const generate = useMutation({ mutationFn: api.generatePlan, onSuccess: invalidate });
  const plan = generate.data || query.data;
  function generatePlan(event: FormEvent<HTMLFormElement>) {
    const data = values(event);
    setInputError(undefined);
    try {
      const input: PlanRequest = {
        days: Number(data.get("days")), servings: Number(data.get("servings")),
        vegetarian: data.get("diet") === "vegetarian",
        excludedAllergens: String(data.get("allergens")).split(",").map(value => value.trim()).filter(Boolean),
        maxPrepMinutes: Number(data.get("prep")), budgetPaise: budgetPaise(String(data.get("budget")))
      };
      generate.mutate(input);
    } catch (error) { setInputError(error as Error); }
  }
  return <>
    <PageHeading title="Weekly meal planner" description="Use what’s in your pantry and make a shopping list for the ingredients you’re missing." />
    <section className="card page-card stack">
      <CardHeading title="Plan preferences" />
      {mode === "household" && <Feedback busy={preferences.isPending || dashboard.isPending} error={preferences.error} />}
      {(mode === "demo" || (!preferences.isPending && !dashboard.isPending)) && <form className="form-grid" onSubmit={generatePlan}>
        <label>Days<input name="days" type="number" min="1" max="7" defaultValue="7" required /></label>
        <label>Servings<input name="servings" type="number" min="1" max="10" defaultValue={Math.min(dashboard.data?.memberCount ?? 2, 10)} required /></label>
        <label>Diet<select name="diet" defaultValue={preferences.data?.vegetarian ? "vegetarian" : "any"}><option value="any">All recipes</option><option value="vegetarian">Vegetarian</option></select></label>
        <label>Budget (₹)<input name="budget" type="text" inputMode="decimal" defaultValue={mode === "household" && dashboard.data ? dashboard.data.budgetPaise / 100 : "2000"} required /></label>
        <label>Max prep time (minutes)<input name="prep" type="number" min="5" max="120" defaultValue={preferences.data?.maxPrepMinutes ?? 45} required /></label>
        <label>Exclude allergens<input name="allergens" placeholder="e.g. dairy, peanuts" defaultValue={preferences.data?.excludedAllergens.join(", ")} maxLength={672} /></label>
        <div className="span-all submit-row"><Submit busy={generate.isPending}><ChefHat size={18} /> Generate meal plan</Submit><small>Check ingredient labels for allergens before cooking.</small></div>
      </form>}
      <Feedback error={generate.error || inputError} />
    </section>
    <Feedback busy={query.isPending} error={query.error} />
    {plan ? <PlanDetails plan={plan} /> : query.isSuccess && <section className="card page-card"><Empty>Choose your preferences and generate a plan.</Empty></section>}
  </>;
}

export function PlanDetails({ plan, shoppingEnabled = true }: { plan: Plan; shoppingEnabled?: boolean }) {
  const { root } = useWorkspace();
  return <div className="split-grid">
    <section className="card page-card"><CardHeading title="Meal plan" description={`${plan.meals.length} meals · ${plan.servings} servings per meal`} />
      {plan.meals.length ? <ul className="meal-preview">{plan.meals.map((meal, index) => <li key={`${meal.day}-${index}`}>
        <MealPhoto meal={meal} index={index} /><div><div className="meal-day">{new Date(meal.day + "T12:00:00").toLocaleDateString("en-IN", { weekday: "short", day: "numeric", month: "short" })}</div>
          <strong>{meal.name}</strong><small><Clock3 size={13} /> {meal.prepMinutes} min {meal.vegetarian && <><span>·</span><Leaf size={13} /> Vegetarian</>}</small>
          <details className="meal-details"><summary>Ingredients</summary><ul>{meal.ingredients.map(ingredient => <li key={ingredient.ingredient}>{title(ingredient.ingredient)} · {ingredient.quantity} {units(ingredient.unit)}</li>)}</ul></details>
        </div>
      </li>)}</ul> : <Empty>No recipes fit the selected preferences.</Empty>}
    </section>
    <section className="card page-card stack">
      <CardHeading title="Shopping list" description={`Estimated groceries: ${money(plan.estimatedCostPaise)}`} />
      <span className={`pill ${plan.withinBudget ? "success" : "warning"}`}>{plan.withinBudget ? "Within budget" : "Over budget"}</span>
      <p className="muted">{plan.explanation}</p>
      <Needs needs={plan.needs} />
      {shoppingEnabled && plan.needs.length > 0 && <Link to={`${root}/budget`} className="button primary"><IndianRupee size={17} /> Find best prices <ArrowRight size={17} /></Link>}
    </section>
  </div>;
}

function Needs({ needs }: { needs: Need[] }) {
  if (!needs.length) return <p className="muted">Your pantry covers the ingredients for this plan.</p>;
  return <ul className="line-items">{needs.map(need => <li key={`${need.ingredient}-${need.unit}`}><strong>{title(need.ingredient)}</strong><span>{need.quantity} {units(need.unit)}</span></li>)}</ul>;
}

export function OptimizerView() {
  const { api, key, root } = useWorkspace();
  const navigate = useNavigate();
  const invalidate = useInvalidate();
  const plan = useQuery({ queryKey: [...key, "plan"], queryFn: api.plan });
  const [budget, setBudget] = useState<string>();
  const [effectiveBudget, setEffectiveBudget] = useState<number>();
  const [inputError, setInputError] = useState<Error>();
  const optimize = useMutation({ mutationFn: api.optimize });
  const review = useMutation({ mutationFn: (amount: number) => api.review(amount), onSuccess: () => { invalidate(); navigate(`${root}/cart`); } });
  const amount = budget ?? ((plan.data?.budgetPaise ?? 200000) / 100).toString();
  function optimizeList(event: FormEvent<HTMLFormElement>) {
    values(event);
    setInputError(undefined);
    try {
      const next = budgetPaise(amount);
      setEffectiveBudget(next);
      optimize.mutate(next);
    } catch (error) { setInputError(error as Error); }
  }
  return <>
    <PageHeading title="Budget optimizer" description="Choose pack sizes for your shopping list within a set budget." />
    <div className="split-grid">
      <section className="card page-card stack">
        <CardHeading title="Set a shopping budget" description="The optimizer uses the missing ingredients from your latest meal plan." />
        <Feedback busy={plan.isPending} error={plan.error || inputError || optimize.error} />
        {plan.isSuccess && plan.data && <form className="stack" onSubmit={optimizeList}>
          <label>Budget (₹)<input name="budget" value={amount} onChange={event => { setBudget(event.target.value); setEffectiveBudget(undefined); optimize.reset(); }} type="text" inputMode="decimal" required /></label>
          <Submit busy={optimize.isPending} disabled={!plan.data.needs.length}><IndianRupee size={17} /> Optimize shopping list</Submit>
        </form>}
        {plan.isSuccess && !plan.data && <Empty action={<Link to={`${root}/planner`} className="button secondary"><CalendarDays size={17} /> Open meal planner</Link>}>Create a meal plan to get a shopping list.</Empty>}
        {plan.data && <Needs needs={plan.data.needs} />}
      </section>
      <section className="card page-card stack">
        <CardHeading title="Recommended packs" />
        {optimize.data && effectiveBudget !== undefined ? <>
          <p className="muted">{optimize.data.explanation}</p>
          {optimize.data.items.length ? <LineItems items={optimize.data.items} /> : <Empty>No packs fit this budget.</Empty>}
          {optimize.data.unfulfilled.length > 0 && <div className="status-box status-warning"><div><strong>Unfulfilled ingredients</strong><Needs needs={optimize.data.unfulfilled} /></div></div>}
          <dl className="summary"><div><dt>Pack total</dt><dd>{money(optimize.data.totalPaise)}</dd></div><div><dt>Budget remaining</dt><dd>{money(optimize.data.remainingPaise)}</dd></div></dl>
          {optimize.data.unfulfilled.some(item => item.mandatory) && <p className="muted">Increase the budget or revise the plan to cover all required ingredients.</p>}
          <Submit busy={review.isPending} disabled={!optimize.data.items.length || optimize.data.unfulfilled.some(item => item.mandatory)} onClick={() => review.mutate(effectiveBudget)}><ShoppingCart size={17} /> Prepare cart for review</Submit>
          <Feedback error={review.error} />
        </> : <Empty>Run the optimizer to compare packs.</Empty>}
      </section>
    </div>
  </>;
}

export function CartView() {
  const { api, key, role, root } = useWorkspace();
  const canApprove = role !== "MEMBER";
  const query = useQuery({ queryKey: [...key, "cart"], queryFn: api.cart });
  const invalidate = useInvalidate();
  const [accepted, setAccepted] = useState<number>();
  const [checkoutKey, setCheckoutKey] = useState<{ version: number; key: string }>();
  const approve = useMutation({ mutationFn: api.approve, onSettled: invalidate });
  const simulate = useMutation({
    mutationFn: ({ version, key }: { version: number; key: string }) => api.simulate(version, key),
    onSettled: invalidate
  });
  const cart = query.data;
  function checkout(version: number) {
    const key = checkoutKey?.version === version ? checkoutKey.key : crypto.randomUUID();
    setCheckoutKey({ version, key });
    simulate.mutate({ version, key });
  }
  return <>
    <PageHeading title="Cart review" description="Check items, quantities, fees, and delivery details before approving your simulated cart." />
    <Feedback busy={query.isPending} error={query.error} />
    {cart && (!cart.items.length ? <section className="card page-card">
      <Empty action={<Link className="button primary" to={`${root}/groceries`}><ShoppingBasket size={17} /> Browse groceries</Link>}>Your cart is empty.</Empty>
    </section> : <div className="split-grid">
      <section className="card page-card stack"><CardHeading title="Items in your cart" description="Synthetic grocery catalog" /><LineItems items={cart.items} /></section>
      <section className="card page-card stack"><CardHeading title="Order summary" />
        <span className={`pill ${cart.state === "CONFIRMED" ? "success" : "warning"}`}>{title(cart.state.toLowerCase())}</span>
        <dl className="summary"><div><dt>Items subtotal</dt><dd>{money(cart.subtotalPaise)}</dd></div><div><dt>Delivery fee</dt><dd>{money(cart.deliveryFeePaise)}</dd></div><div className="total"><dt>Review total</dt><dd>{money(cart.totalPaise)}</dd></div></dl>
        <div className="status-box"><ShieldCheck size={19} /><div><strong>Simulated delivery</strong><p>{cart.deliveryLabel}</p>{cart.expiresAt && cart.state !== "CONFIRMED" && <p>Review expires at {new Date(cart.expiresAt).toLocaleTimeString("en-IN", { hour: "numeric", minute: "2-digit" })}.</p>}</div></div>
        {!canApprove && ["REVIEW_REQUIRED", "APPROVED"].includes(cart.state) &&
          <div className="status-box"><ShieldCheck size={18} /> A household owner or manager can approve and simulate checkout.</div>}
        {canApprove && cart.state === "REVIEW_REQUIRED" && <>
          <label className="check-label"><input type="checkbox" checked={accepted === cart.version} onChange={event => setAccepted(event.target.checked ? cart.version : undefined)} /> I approve this simulated cart and total.</label>
          <Submit disabled={accepted !== cart.version} busy={approve.isPending} onClick={() => approve.mutate(cart.version)}><ShieldCheck size={18} /> Approve simulated cart</Submit>
        </>}
        {canApprove && cart.state === "APPROVED" && <Submit busy={simulate.isPending} onClick={() => checkout(cart.version)}><ShoppingCart size={18} /> Simulate checkout</Submit>}
        {cart.state === "CONFIRMED" && <div className="status-box status-success" role="status"><CheckCircle2 size={20} /><div><strong>Simulated checkout confirmed</strong><p>{cart.confirmationId}</p></div></div>}
        {!["REVIEW_REQUIRED", "APPROVED", "CONFIRMED"].includes(cart.state) && <Link className="button secondary" to={`${root}/budget`}>Prepare a new review <ArrowRight size={17} /></Link>}
        <Feedback error={approve.error || simulate.error} />
      </section>
    </div>)}
  </>;
}
