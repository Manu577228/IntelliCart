import { lazy, Suspense, useCallback, useEffect, useRef, useState, type ReactNode } from "react";
import { Link, NavLink, Navigate, Outlet, Route, Routes, useLocation } from "react-router-dom";
import { AnimatePresence, motion } from "framer-motion";
import {
  ArrowRight, Bell, BookOpen, CalendarDays, ChartNoAxesCombined, ChevronDown,
  CircleHelp, CookingPot, HandCoins, LayoutDashboard, Menu, Moon, Package, Plug, Settings,
  ShieldCheck, ShoppingBag, ShoppingBasket, ShoppingCart, Sparkles, Sun, Users, WifiOff, X
} from "lucide-react";
import { useQuery } from "@tanstack/react-query";
import { title } from "./api";
import { AccountBoundary, AccountEntry, HouseholdRoute, HouseholdSettings, JoinHousehold, useAccount } from "./account";
import { useWorkspace } from "./workspace";
import { DashboardView, AnalyticsView, NotificationView } from "./dashboard";
import { PantryView, PlannerView, OptimizerView, CartView } from "./planning";
import { AssistantView, GroceryView, RestaurantView, GroupView, SettingsView, IntegrationView } from "./workflows";
import { Feedback, PageHeading, useOnline } from "./ui";

const VerifyEmailView = lazy(() => import("./accountRecovery").then(module => ({ default: module.VerifyEmailView })));
const PasswordRecoveryView = lazy(() => import("./accountRecovery").then(module => ({ default: module.PasswordRecoveryView })));
const CheckoutRehearsalView = lazy(() => import("./checkoutRehearsal").then(module => ({ default: module.CheckoutRehearsalView })));
const SharedGroupsView = lazy(() => import("./sharedGroups").then(module => ({ default: module.SharedGroupsView })));

const sections = [
  { title: "WORKSPACE", items: [
    ["Dashboard", "", LayoutDashboard],
    ["AI Assistant", "assistant", Sparkles],
    ["Pantry", "pantry", Package],
    ["Meal Planner", "planner", CalendarDays]
  ] },
  { title: "COMMERCE", items: [
    ["Grocery Discovery", "groceries", ShoppingBasket],
    ["Restaurant Discovery", "restaurants", CookingPot],
    ["Budget Optimizer", "budget", HandCoins],
    ["Cart Review", "cart", ShoppingCart],
    ["Group Orders", "groups", Users]
  ] },
  { title: "HOUSEHOLD", items: [
    ["Analytics", "analytics", ChartNoAxesCombined],
    ["Notifications", "notifications", Bell],
    ["Settings", "settings", Settings],
    ["Integrations", "integration", Plug]
  ] }
] as const;

function Logo({ href = "/" }: { href?: string }) {
  return <Link className="logo" to={href} aria-label="IntelliCart home">
    <span className="logo-mark"><ShoppingCart size={21} aria-hidden="true" /></span>
    <span>Intelli<span>Cart</span></span>
  </Link>;
}

const workspaceRoutes = <>
  <Route index element={<DashboardView />} />
  <Route path="assistant" element={<AssistantView />} />
  <Route path="pantry" element={<PantryView />} />
  <Route path="planner" element={<PlannerView />} />
  <Route path="groceries" element={<GroceryView />} />
  <Route path="restaurants" element={<RestaurantView />} />
  <Route path="budget" element={<OptimizerView />} />
  <Route path="cart" element={<CartView />} />
  <Route path="groups" element={<GroupRoute />} />
  <Route path="analytics" element={<AnalyticsView />} />
  <Route path="notifications" element={<NotificationView />} />
  <Route path="settings" element={<SettingsRoute />} />
  <Route path="integration" element={<IntegrationView />} />
</>;

export function App() {
  return <Routes>
    <Route index element={<Landing />} />
    <Route path="app" element={<Shell />}>{workspaceRoutes}</Route>
    <Route element={<AccountBoundary />}>
      <Route path="start" element={<AccountEntry />} />
      <Route path="join" element={<JoinHousehold />} />
      <Route path="verify-email" element={<OnlineRoute title="Verify your email"><VerifyEmailView /></OnlineRoute>} />
      <Route path="recover-password" element={<OnlineRoute title="Reset your password"><PasswordRecoveryView /></OnlineRoute>} />
      <Route path="home" element={<HouseholdRoute><Shell /></HouseholdRoute>}>
        {workspaceRoutes}
        <Route path="checkout-rehearsal" element={<OnlineRoute title="Checkout rehearsal"><CheckoutRehearsalView /></OnlineRoute>} />
      </Route>
    </Route>
    <Route path="*" element={<Navigate to="/" replace />} />
  </Routes>;
}

function OnlineRoute({ title, children }: { title: string; children: ReactNode }) {
  const online = useOnline();
  if (!online) return <PageHeading title={title} description="Reconnect to continue." />;
  return <Suspense fallback={<Feedback busy />}>{children}</Suspense>;
}

function GroupRoute() {
  const { mode } = useWorkspace();
  return mode === "demo" ? <GroupView /> : <OnlineRoute title="Group orders"><SharedGroupsView /></OnlineRoute>;
}

function SettingsRoute() {
  const { mode } = useWorkspace();
  return mode === "demo" ? <SettingsView /> : <HouseholdSettings />;
}

function Shell() {
  const location = useLocation();
  const { api, key, mode, role, root } = useWorkspace();
  const account = useAccount();
  const demo = mode === "demo";
  const [drawer, showDrawer] = useState(false);
  const [guide, showGuide] = useState(false);
  const [dark, setDark] = useState(() => localStorage.getItem("intellicart-theme") === "dark");
  const online = useOnline();
  const menuButton = useRef<HTMLButtonElement>(null);
  const sidebar = useRef<HTMLElement>(null);
  const guideTrigger = useRef<HTMLElement | null>(null);
  const openGuide = useCallback((trigger: HTMLElement) => {
    guideTrigger.current = sidebar.current?.contains(trigger) && menuButton.current?.offsetParent
      ? menuButton.current : trigger;
    showDrawer(false);
    showGuide(true);
  }, []);
  const closeGuide = useCallback(() => showGuide(false), []);
  const { data } = useQuery({ queryKey: [...key, "dashboard"], queryFn: api.dashboard });
  const activePage = location.pathname === "/home/checkout-rehearsal" ? "Checkout rehearsal" : sections.flatMap(section => [...section.items])
    .find(([, path]) => location.pathname === (path ? `${root}/${path}` : root))?.[0] || "Dashboard";
  useEffect(() => {
    document.documentElement.dataset.theme = dark ? "dark" : "light";
    localStorage.setItem("intellicart-theme", dark ? "dark" : "light");
    return () => { delete document.documentElement.dataset.theme; };
  }, [dark]);
  useEffect(() => {
    if (!drawer) return;
    const focusTarget = sidebar.current?.querySelector<HTMLButtonElement>(".sidebar-close");
    focusTarget?.focus();
    const breakpoint = window.matchMedia("(max-width: 760px)");
    const close = (event: KeyboardEvent) => {
      if (event.key === "Escape") showDrawer(false);
      else if (sidebar.current) trapTab(sidebar.current, event);
    };
    const onResize = (event: MediaQueryListEvent) => { if (!event.matches) showDrawer(false); };
    document.addEventListener("keydown", close);
    breakpoint.addEventListener("change", onResize);
    return () => {
      document.removeEventListener("keydown", close);
      breakpoint.removeEventListener("change", onResize);
      requestAnimationFrame(() => menuButton.current?.focus());
    };
  }, [drawer]);
  useEffect(() => {
    document.title = `${activePage} · IntelliCart`;
  }, [activePage]);

  return <div className="app-shell">
    <a className="skip-link" href="#main">Skip to content</a>
    {drawer && <button type="button" className="drawer-overlay" aria-label="Close navigation" onClick={() => showDrawer(false)} />}
    <aside ref={sidebar} inert={guide} className={`sidebar ${drawer ? "open" : ""}`}>
      <div className="sidebar-brand"><Logo href={root} /><button type="button" className="icon-button sidebar-close" aria-label="Close menu" onClick={() => showDrawer(false)}><X size={20} /></button></div>
      {demo ? <button type="button" className="workspace" onClick={event => openGuide(event.currentTarget)}>
        <span className="workspace-mark">H</span><span><strong>{data?.householdName || "Demo Household"}</strong><small>Personal workspace</small></span><ChevronDown size={15} />
      </button> : <Link className="workspace" to="/home/settings" onClick={() => showDrawer(false)}>
        <span className="workspace-mark" aria-hidden="true"><Users size={17} /></span>
        <span><strong>{data?.householdName || account?.session?.households.find(item => item.id === account.session?.activeHouseholdId)?.name || "Household"}</strong>
          <small>{role && title(role.toLowerCase())}</small></span><ChevronDown size={15} />
      </Link>}
      <nav aria-label="Main navigation">
        {sections.map(section => <div className="nav-group" key={section.title}>
          <div className="nav-label">{section.title}</div>
          {section.items.map(([label, path, Icon]) => <NavLink className="nav-link" to={path ? `${root}/${path}` : root} end key={path} onClick={() => showDrawer(false)}>
            <Icon size={18} strokeWidth={1.8} /><span>{label}</span>
          </NavLink>)}
        </div>)}
      </nav>
      <div className="sidebar-bottom">
        {demo ? <><button type="button" className="nav-link" onClick={event => openGuide(event.currentTarget)}><CircleHelp size={18} /> Demo guide</button>
          <div className="sidebar-foot"><span className="mode-dot" /> Synthetic workspace</div></> :
          <Link className="nav-link" to="/app" onClick={() => showDrawer(false)}><BookOpen size={18} /> Open demo</Link>}
      </div>
    </aside>
    <div className="app-body" inert={drawer || guide}>
      <header className="topbar">
        <div className="breadcrumbs">
          <button type="button" ref={menuButton} className="icon-button mobile-menu" aria-label="Open menu" aria-expanded={drawer} onClick={() => showDrawer(true)}><Menu size={22} /></button>
          <span className="breadcrumb-root">Workspace</span><span className="breadcrumb-slash">/</span><strong>{activePage}</strong>
        </div>
        <div className="top-actions">
          {demo ? <button className="demo-badge" type="button" onClick={event => openGuide(event.currentTarget)} title="Demo prices, inventory and transactions are simulated"><span className="mode-dot" /> Demo mode</button> :
            <span className="demo-badge household-badge"><ShieldCheck size={14} /> Private household</span>}
          <button className="icon-button" type="button" aria-label={dark ? "Switch to light theme" : "Switch to dark theme"} onClick={() => setDark(value => !value)}>{dark ? <Sun size={19} /> : <Moon size={19} />}</button>
          <Link className="icon-button notifications-shortcut" to={`${root}/notifications`} aria-label="Open notifications"><Bell size={19} /><span /></Link>
          <Link className="avatar" to={`${root}/settings`} aria-label="Open household settings">{account?.session?.user?.displayName.charAt(0).toUpperCase() || "H"}</Link>
        </div>
      </header>
      {!online && <div className="offline" role="status"><WifiOff size={18} /> You’re offline. Refresh your connection to make changes.</div>}
      <main id="main" tabIndex={-1} className="app-main"><Outlet /></main>
    </div>
    <AnimatePresence>{guide && <Guide close={closeGuide} trigger={guideTrigger.current} />}</AnimatePresence>
  </div>;
}

function trapTab(container: HTMLElement, event: KeyboardEvent) {
  if (event.key !== "Tab") return;
  const focusable = Array.from(container.querySelectorAll<HTMLElement>('a[href], button:not([disabled]), input:not([disabled]), select:not([disabled])'))
    .filter(element => element.offsetParent !== null);
  if (focusable.length === 0) return;
  const first = focusable[0];
  const last = focusable[focusable.length - 1];
  if (event.shiftKey ? document.activeElement === first : document.activeElement === last) {
    event.preventDefault();
    (event.shiftKey ? last : first).focus();
  }
}

function Guide({ close, trigger }: { close: () => void; trigger: HTMLElement | null }) {
  const dialog = useRef<HTMLElement>(null);
  useEffect(() => {
    dialog.current?.querySelector("button")?.focus();
    const handleKey = (event: KeyboardEvent) => {
      if (event.key === "Escape") close();
      else if (dialog.current) trapTab(dialog.current, event);
    };
    document.addEventListener("keydown", handleKey);
    return () => {
      document.removeEventListener("keydown", handleKey);
      requestAnimationFrame(() => { if (!document.querySelector('[aria-modal="true"]')) trigger?.focus(); });
    };
  }, [close, trigger]);
  return <motion.div className="guide-overlay" initial={{ opacity: 0 }} animate={{ opacity: 1 }} exit={{ opacity: 0 }} onClick={close}>
    <motion.section ref={dialog} className="guide card" role="dialog" aria-modal="true" aria-labelledby="guide-title" initial={{ y: 12 }} animate={{ y: 0 }} onClick={event => event.stopPropagation()}>
      <button type="button" className="icon-button" aria-label="Close demo guide" onClick={close}><X size={21} /></button>
      <span className="feature-icon orange"><BookOpen size={23} /></span>
      <h2 id="guide-title">Explore the demo</h2>
      <p>Demo prices, pantry inventory, and transactions are simulated. Your workspace starts with a sample household.</p>
      <ol>
        <li><Link onClick={close} to="/app/pantry">Check your pantry</Link> for ingredients about to expire.</li>
        <li><Link onClick={close} to="/app/planner">Generate a meal plan</Link> around your pantry and budget.</li>
        <li><Link onClick={close} to="/app/budget">Optimize the shopping list</Link> and prepare a cart.</li>
        <li><Link onClick={close} to="/app/cart">Review and approve</Link> the simulated checkout.</li>
      </ol>
      <Link className="button primary" to="/app/planner" onClick={close}>Open meal planner <ArrowRight size={17} /></Link>
    </motion.section>
  </motion.div>;
}

function Landing() {
  useEffect(() => { document.title = "IntelliCart · Household intelligence"; }, []);
  return <div className="landing">
    <header className="landing-header"><Logo /><div><Link className="button secondary" to="/start">Get started</Link><Link className="button primary" to="/app">Try the demo <ArrowRight size={17} /></Link></div></header>
    <main>
      <section className="landing-hero">
        <div><div className="eyebrow"><Sparkles size={15} /> HOUSEHOLD INTELLIGENCE</div>
          <h1>Plan Smarter.<br />Shop Smarter.<br /><em>Spend Smarter.</em></h1>
          <p>Plan meals from what’s already in your pantry, find the packs you need, and keep your household spending in view.</p>
          <Link className="button primary" to="/app">Open demo workspace <ArrowRight size={18} /></Link>
          <small>Sample household. Simulated prices and checkout.</small>
          <Link className="text-link landing-account" to="/start">Sign in or create an account <ArrowRight size={16} /></Link>
        </div>
        <img src="/images/hero.webp" alt="A grain bowl with paneer, chickpeas, avocado and fresh vegetables" width="768" height="640" />
      </section>
      <section aria-label="Product features" className="landing-features">
        <LandingFeature icon={<Package size={24} />} title="Know what you have">Track quantities and expiry dates to use ingredients in time.</LandingFeature>
        <LandingFeature icon={<CalendarDays size={24} />} title="Plan what you’ll cook">Build meals around your household size, preferences and pantry.</LandingFeature>
        <LandingFeature icon={<ShoppingBag size={24} />} title="Shop within budget">Find pack sizes for the missing ingredients and review every cost.</LandingFeature>
      </section>
    </main>
    <footer className="landing-footer">IntelliCart · An independent project by Manu Bharadwaj</footer>
  </div>;
}

function LandingFeature({ icon, title, children }: { icon: ReactNode; title: string; children: ReactNode }) {
  return <article className="card"><span className="feature-icon orange">{icon}</span><h2>{title}</h2><p>{children}</p></article>;
}

