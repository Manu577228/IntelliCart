import { useState, type FormEvent, type ReactNode } from "react";
import { Link } from "react-router-dom";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { motion } from "framer-motion";
import {
  ArrowDownRight, ArrowRight, ArrowUpRight, BellRing, CalendarDays, CalendarRange, ChevronRight,
  Clock3, IndianRupee, Leaf, Package, Plus, ShoppingBasket, Sparkles
} from "lucide-react";
import { budgetPaise, money, units, type Analytics } from "./api";
import { CardHeading, Empty, expiry, Feedback, MealPhoto, PageHeading, Submit, values } from "./ui";
import { useWorkspace } from "./workspace";

const todayLabel = new Intl.DateTimeFormat("en-IN", { weekday: "short", day: "numeric", month: "short" });
const planDate = (day: string) => todayLabel.format(new Date(day + "T12:00:00"));

export function DashboardView() {
  const { api, key, mode, root } = useWorkspace();
  const query = useQuery({ queryKey: [...key, "dashboard"], queryFn: api.dashboard });
  const data = query.data;
  const ratio = data?.budgetPaise ? Math.round(data.spentPaise * 100 / data.budgetPaise) : 0;
  const expiring = [...(data?.pantry || [])].sort((a, b) => expiry(a).days - expiry(b).days).filter(item => expiry(item).days <= 3);
  const meals = data?.plan?.meals.slice(0, 3) || [];

  return <>
    <PageHeading title="Your household at a glance" description="Plan meals, keep track of your pantry, and stay on budget."
      action={<span className="date-chip"><CalendarRange size={17} /> {todayLabel.format(new Date())}</span>} />
    <motion.section className="dashboard-hero" initial={{ opacity: 0.92, y: 4 }} animate={{ opacity: 1, y: 0 }}>
      <div className="hero-copy">
        <div className="hero-tag"><Sparkles size={14} /> SMART MEAL PLANNING</div>
        <h2>Good meals start<br className="hero-break" /> in your pantry.</h2>
        <p>Build a weekly meal plan using what you have.<br className="hero-break" /> Shop only for what’s missing.</p>
        <Link to={`${root}/planner`} className="button hero-button"><CalendarDays size={17} /> Plan your meals <ArrowRight size={17} /></Link>
      </div>
      <div className="hero-art" aria-hidden="true" />
    </motion.section>
    <Feedback busy={!data && query.isPending} error={query.error} />
    {data && <>
      <section aria-label="Household summary" className="stats">
        <Stat href={`${root}/analytics`} label={mode === "demo" ? "Weekly spend" : "Recorded weekly spend"} icon={<IndianRupee size={20} />} color="orange" value={money(data.spentPaise)} description={`of ${money(data.budgetPaise)} budget`} badge={`${ratio}% used`} />
        <Stat href={`${root}/pantry`} label="Pantry items" icon={<Package size={21} />} color="green" value={data.pantryCount}
          description={data.expiringCount ? `${data.expiringCount} expiring soon` : "No items expiring soon"} />
        <Stat href={`${root}/planner`} label="Meals planned" icon={<CalendarDays size={21} />} color="purple" value={data.mealsPlanned} description="In your current plan" />
        <Stat href={`${root}/budget`} label="Shopping list" icon={<ShoppingBasket size={21} />} color="gold" value={data.shoppingCount} description="Ingredients to buy" />
      </section>
      <div className="dashboard-grid">
        <section className="card dashboard-card">
          <CardHeading title="Your meal plan" description="What’s cooking this week" href={`${root}/planner`} action="View planner" />
          {meals.length ? <ul className="meal-preview">
            {meals.map((meal, index) => <li key={`${meal.day}-${index}`}>
              <MealPhoto meal={meal} index={index} />
              <div><div className="meal-day">{planDate(meal.day)}</div><strong>{meal.name}</strong>
                <small><Clock3 size={13} /> {meal.prepMinutes} min {meal.vegetarian && <><span aria-hidden="true">·</span><Leaf size={13} /> Vegetarian</>}</small></div>
              <Link className="icon-button row-arrow" to={`${root}/planner`} aria-label={`Open meal planner for ${meal.name}`}><ChevronRight size={18} /></Link>
            </li>)}
          </ul> : <Empty action={<Link className="button secondary" to={`${root}/planner`}><Plus size={17} /> Create a plan</Link>}>No meals planned yet.</Empty>}
        </section>
        <section className="card dashboard-card">
          <CardHeading title="Expiring soon" description="Use these ingredients first" href={`${root}/pantry`} action="View pantry" />
          {expiring.length ? <ul className="expiry-list">{expiring.slice(0, 4).map((item, index) => <li key={item.id}>
            <span className={`ingredient-icon ${["green", "gold", "orange", "purple"][index % 4]}`}><Leaf size={18} /></span>
            <div><strong>{item.name}</strong><small>{item.quantity} {units(item.unit)}</small></div>
            <span className={`pill ${expiry(item).className}`}>{expiry(item).label}</span>
          </li>)}</ul> : <Empty>There’s nothing expiring in the next three days.</Empty>}
        </section>
      </div>
      <div className="dashboard-grid bottom-grid">
        <section className="card dashboard-card"><CardHeading title="Spending trend" href={`${root}/analytics`} action="View analytics" /><Trend data={data.analytics} /></section>
        <section className="card dashboard-card">
          <CardHeading title="Quick actions" />
          <div className="quick-links">
            <Link to={`${root}/assistant`}><span className="feature-icon orange"><Sparkles size={19} /></span><strong>Ask the assistant</strong><ArrowRight size={17} /></Link>
            <Link to={`${root}/pantry`}><span className="feature-icon green"><Plus size={20} /></span><strong>Update your pantry</strong><ArrowRight size={17} /></Link>
            <Link to={`${root}/budget`}><span className="feature-icon purple"><IndianRupee size={19} /></span><strong>Optimize your budget</strong><ArrowRight size={17} /></Link>
          </div>
        </section>
      </div>
    </>}
  </>;
}

function Stat({ href, label, icon, color, value, description, badge }: { href: string; label: string; icon: ReactNode; color: string; value: ReactNode; description: string; badge?: string }) {
  return <Link to={href} className="card stat">
    <div className="stat-top"><span className={`feature-icon ${color}`}>{icon}</span><ArrowUpRight size={17} className="stat-arrow" /></div>
    <p>{label}</p><strong>{value}</strong><small>{description}</small>{badge && <span className="pill quiet stat-badge"><ArrowDownRight size={12} /> {badge}</span>}
  </Link>;
}

function Trend({ data }: { data: Analytics }) {
  if (!data.weekly.length) return <Empty>No spending for this period.</Empty>;
  const peak = Math.max(...data.weekly.map(entry => entry.spentPaise), 1);
  return <div className="bar-chart" role="group" aria-label="Spending by week">
    {data.weekly.map((entry, index) => <div className="chart-col" key={`${entry.label}-${index}`}>
      <strong>{money(entry.spentPaise)}</strong>
      <div className="chart-track" aria-hidden="true"><div className={index === data.weekly.length - 1 ? "active" : ""} style={{ height: `${Math.max(2, (entry.spentPaise / peak) * 100)}%` }} /></div>
      <small>{entry.label}</small>
    </div>)}
  </div>;
}

export function AnalyticsView() {
  const { api, key, mode, root } = useWorkspace();
  const query = useQuery({ queryKey: [...key, "analytics"], queryFn: api.analytics });
  const data = query.data;
  return <>
    <PageHeading title="Analytics" description={mode === "demo" ? "See what your demo household spends and how often you update the pantry." : "Track recorded expenses, inventory changes, and simulated checkouts separately."} />
    <Feedback busy={query.isPending} error={query.error} />
    {data && <>
      <section className="stats" aria-label="Spending and pantry statistics">
        <Stat href={`${root}/budget`} label={mode === "demo" ? "Weekly spend" : "Recorded weekly spend"} icon={<IndianRupee size={20} />} color="orange" value={money(data.spentPaise)} description={`of ${money(data.budgetPaise)} budget`} />
        <Stat href={`${root}/cart`} label="Simulated checkouts" icon={<ShoppingBasket size={21} />} color="purple" value={data.confirmedCarts} description="Confirmed simulations" />
        <Stat href={`${root}/pantry`} label="Inventory movements" icon={<Package size={21} />} color="green" value={data.inventoryMovements} description="Recorded pantry changes" />
      </section>
      <section className="card dashboard-card"><CardHeading title="Weekly spending" description={mode === "demo" ? "Synthetic spending history in Indian rupees" : "Household expenses recorded in Indian rupees"} /><Trend data={data} /></section>
    </>}
    {mode === "household" && <SpendingView />}
  </>;
}

export function NotificationView() {
  const { api, key } = useWorkspace();
  const query = useQuery({ queryKey: [...key, "notifications"], queryFn: api.notifications });
  return <>
    <PageHeading title="Notifications" description="Expiry and stock reminders from your household." />
    <Feedback busy={query.isPending} error={query.error} />
    {query.data && <section className="card page-card">
      {query.data.length ? <ul className="record-list">{query.data.map(item => <li key={item.id}>
        <span className="feature-icon orange"><BellRing size={20} /></span>
        <div><strong>{item.title}</strong><p>{item.description}</p></div>
        <span className="pill warning">{item.severity.toLowerCase()}</span>
      </li>)}</ul> : <Empty>You’re all caught up.</Empty>}
    </section>}
  </>;
}

function SpendingView() {
  const { api, key } = useWorkspace();
  const client = useQueryClient();
  const query = useQuery({ queryKey: [...key, "spending"], queryFn: api.spending });
  const [inputError, setInputError] = useState<Error>();
  const [formVersion, setFormVersion] = useState(0);
  const save = useMutation({
    mutationFn: api.recordSpending,
    onSuccess: data => {
      client.setQueryData([...key, "spending"], data);
      void client.invalidateQueries({ queryKey: [...key, "analytics"] });
      void client.invalidateQueries({ queryKey: [...key, "dashboard"] });
      setFormVersion(value => value + 1);
    }
  });
  const date = new Date();
  const today = [date.getFullYear(), String(date.getMonth() + 1).padStart(2, "0"), String(date.getDate()).padStart(2, "0")].join("-");
  function submit(event: FormEvent<HTMLFormElement>) {
    const fields = values(event);
    setInputError(undefined);
    try {
      save.mutate({ label: String(fields.get("label")).trim(), amountPaise: budgetPaise(String(fields.get("amount"))),
        spentOn: String(fields.get("date")) });
    } catch (error) { setInputError(error as Error); }
  }
  return <section className="card page-card stack">
    <CardHeading title="Household expenses" description="Record what you paid. Simulated carts stay out of these totals." />
    <form className="inline-form" key={formVersion} onSubmit={submit}>
      <label>Expense name<input name="label" maxLength={100} required /></label>
      <label>Amount (₹)<input name="amount" inputMode="decimal" required /></label>
      <label>Expense date<input type="date" name="date" defaultValue={today} max={today} required /></label>
      <Submit busy={save.isPending}><Plus size={16} /> Record expense</Submit>
    </form>
    <Feedback busy={query.isPending} error={inputError || save.error || query.error} />
    {query.data && (query.data.length ? <ul className="line-items">{query.data.map(item => <li key={item.id}>
      <div><strong>{item.label}</strong><small>{planDate(item.spentOn)}</small></div><strong>{money(item.amountPaise)}</strong>
    </li>)}</ul> : <Empty>No expenses recorded yet.</Empty>)}
  </section>;
}
