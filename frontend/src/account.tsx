import { createContext, useContext, useState, type FormEvent, type ReactNode } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { ArrowLeft, ArrowRight, Check, Copy, Download, House, KeyRound, LogOut, MailCheck, Plus, ShieldCheck, Users } from "lucide-react";
import { Link, Navigate, Outlet, useLocation, useNavigate } from "react-router-dom";
import { accountApi, title, type AccountPreferences, type AccountSession, type Household, type Invitation } from "./api";
import { CardHeading, Empty, Feedback, PageHeading, Submit, values } from "./ui";
import { HouseholdWorkspace, useWorkspace, useWorkspacePreferences } from "./workspace";

const accountKey = ["account", "session"] as const;
type SessionContext = {
  session: AccountSession | undefined;
  loading: boolean;
  error: Error | null;
  update: (next: AccountSession) => void;
  refresh: () => Promise<void>;
};
const AccountContext = createContext<SessionContext | null>(null);

export function AccountBoundary() {
  const client = useQueryClient();
  const account = useQuery({ queryKey: accountKey, queryFn: accountApi.session, staleTime: 0 });
  const update = (session: AccountSession) => {
    const previous = client.getQueryData<AccountSession>(accountKey);
    void client.cancelQueries({ queryKey: accountKey });
    if (previous?.user?.id !== session.user?.id || previous?.user?.emailVerified !== session.user?.emailVerified
      || previous?.activeHouseholdId !== session.activeHouseholdId) {
      void client.cancelQueries({ queryKey: ["household"] });
      client.removeQueries({ queryKey: ["household"] });
    }
    if (previous?.user?.id !== session.user?.id) {
      void client.cancelQueries({ queryKey: ["integrations"] });
      client.removeQueries({ queryKey: ["integrations"] });
    }
    client.setQueryData(accountKey, session);
  };
  return <AccountContext.Provider value={{ session: account.data, loading: account.isPending, error: account.error,
    update, refresh: async () => { await account.refetch(); } }}><Outlet /></AccountContext.Provider>;
}

export function useAccount() {
  return useContext(AccountContext);
}

export function HouseholdRoute({ children }: { children: ReactNode }) {
  const account = useAccount()!;
  const location = useLocation();
  if (account.loading || account.error || !account.session?.enabled) return <AccountEntry />;
  if (!account.session.user) return <Navigate replace to="/start" state={{ from: location.pathname }} />;
  if (requiresEmailVerification(account.session)) return <VerificationGate />;
  const household = account.session.households.find(item => item.id === account.session?.activeHouseholdId);
  if (!household) return <AccountCard title="Set up your household" icon={<House size={23} />} description="Create a private household or open the invitation link shared with you.">
    <WorkspaceControls session={account.session} />
    <SignOut />
  </AccountCard>;
  const accountId = account.session.user.id;
  return <HouseholdWorkspace accountId={accountId} householdId={household.id} role={household.role} key={`${accountId}:${household.id}`}>
    {children}
  </HouseholdWorkspace>;
}

type AuthMode = "login" | "register";

export function AccountCard({ title, description, icon, children }: {
  title: string;
  description?: string;
  icon: ReactNode;
  children?: ReactNode;
}) {
  return <main className="onboarding account-entry">
    <Link to="/" className="logo" aria-label="IntelliCart home"><span className="logo-mark"><House size={21} aria-hidden="true" /></span>
      <span>Intelli<span>Cart</span></span></Link>
    <section className="card">
      <span className="feature-icon orange" aria-hidden="true">{icon}</span>
      <h1>{title}</h1>
      {description && <p>{description}</p>}
      {children}
    </section>
  </main>;
}

export function AccountUnavailable({ error, loading, refresh }: Pick<SessionContext, "error" | "loading" | "refresh">) {
  return <AccountCard title="Household account" icon={<KeyRound size={23} />}>
    <Feedback busy={loading} error={error} />
    {!loading && (error
      ? <button className="button secondary" type="button" onClick={() => { void refresh(); }}>Try again</button>
      : <p>Account access is unavailable on this installation. The demo is available without an account.</p>)}
    <Link className="text-link" to="/app">Open demo workspace <ArrowRight size={16} /></Link>
  </AccountCard>;
}

export function AccountEntry() {
  const account = useAccount()!;
  const location = useLocation();
  if (account.loading || account.error || !account.session?.enabled) return <AccountUnavailable {...account} />;
  if (account.session.user) {
    if (requiresEmailVerification(account.session)) return <VerificationGate />;
    const from = typeof location.state?.from === "string" && /^\/home(?:\/[^?#]*)?$/.test(location.state.from)
      ? location.state.from : "/home";
    return <Navigate replace to={from} />;
  }
  return <Authentication />;
}

function Authentication({ invited = false }: { invited?: boolean }) {
  const { session, update } = useAccount()!;
  const [mode, setMode] = useState<AuthMode>("login");
  const register = mode === "register";
  const auth = useMutation({
    gcTime: 0,
    mutationFn: (fields: { email: string; password: string; displayName: string }) => register
      ? accountApi.register(fields) : accountApi.login({ email: fields.email, password: fields.password }),
    onSuccess: update
  });
  function submit(event: FormEvent<HTMLFormElement>) {
    const form = values(event);
    const fields = {
      email: String(form.get("email")).trim(),
      password: String(form.get("password")),
      displayName: String(form.get("displayName") ?? "").trim()
    };
    auth.mutate(fields);
  }
  return <AccountCard title={register ? "Create an account" : "Sign in to IntelliCart"} icon={<KeyRound size={23} />}
    description={invited ? "Use the email address on your invitation." : "Keep pantry changes, meal plans and household activity across visits."}>
    <form key={mode} className="stack" onSubmit={submit}>
      {register && <label>Display name<input name="displayName" autoComplete="name" maxLength={120} required /></label>}
      <label>Email<input name="email" type="email" autoComplete="username" maxLength={320} required /></label>
      <label>Password<input name="password" type="password" autoComplete={register ? "new-password" : "current-password"}
        minLength={register ? 12 : undefined} maxLength={160} required aria-describedby={register ? "password-note" : undefined} /></label>
      {register && <small id="password-note" className="muted">Use at least 12 characters.</small>}
      <Feedback error={auth.error} />
      <Submit busy={auth.isPending}>{register ? "Create account" : "Sign in"} <ArrowRight size={17} /></Submit>
    </form>
    <button className="text-button account-mode" type="button" disabled={auth.isPending}
      onClick={() => { auth.reset(); setMode(register ? "login" : "register"); }}>
      {register ? "Already have an account? Sign in" : "Create an account"}
    </button>
    {!register && session?.emailDeliveryEnabled && <Link className="text-link" to="/recover-password">Forgot your password?</Link>}
    <Link className="text-link" to={invited ? "/" : "/app"}><ArrowLeft size={16} /> {invited ? "Back to home" : "Explore the demo"}</Link>
  </AccountCard>;
}

export function JoinHousehold() {
  const account = useAccount()!;
  const navigate = useNavigate();
  const { hash } = useLocation();
  const token = new URLSearchParams(hash.slice(1)).get("token") ?? "";
  const accept = useMutation({
    mutationFn: () => accountApi.accept(token),
    onSuccess: next => { account.update(next); navigate("/home", { replace: true }); }
  });
  if (!/^[A-Za-z0-9_-]{43}$/.test(token)) return <AccountCard title="Household invitation" icon={<Users size={23} />}
    description="Open the complete invitation link provided by the owner." />;
  if (account.loading || account.error || !account.session?.enabled) return <AccountUnavailable {...account} />;
  if (!account.session.user) return <Authentication invited />;
  if (requiresEmailVerification(account.session)) return <VerificationGate keepPage />;
  return <AccountCard title="Join a household" icon={<Users size={23} />}
    description={`Accept this invitation for ${account.session.user.email}. It must match the invitation address.`}>
    <Submit onClick={() => accept.mutate()} busy={accept.isPending}>Accept invitation <ArrowRight size={17} /></Submit>
    <Feedback error={accept.error} />
    <SignOut keepPage />
  </AccountCard>;
}

function requiresEmailVerification(session: AccountSession) {
  return session.emailVerificationRequired && !session.user?.emailVerified;
}

function VerificationGate({ keepPage = false }: { keepPage?: boolean }) {
  const account = useAccount()!;
  const session = account.session!;
  const [checking, setChecking] = useState(false);
  const [checked, setChecked] = useState(false);
  const resend = useMutation({ mutationFn: accountApi.requestEmailVerification });
  async function refresh() {
    setChecking(true);
    setChecked(false);
    try { await account.refresh(); }
    finally { setChecked(true); setChecking(false); }
  }
  return <AccountCard title="Verify your email" icon={<MailCheck size={23} />}
    description={`Confirm ${session.user?.email} before opening your household workspace.`}>
    {session.emailDeliveryEnabled ? <>
      <p>Open the verification link in your inbox. If it has expired, request a new message.</p>
      <div className="submit-row">
        <Submit onClick={() => resend.mutate()} busy={resend.isPending}><MailCheck size={17} /> Resend verification email</Submit>
        <Submit secondary onClick={() => { void refresh(); }} busy={checking}>I’ve verified my email</Submit>
      </div>
      {resend.isSuccess && <p className="status-box status-success" role="status">Verification email requested.</p>}
      {checked && <p role="status">This email is still awaiting verification.</p>}
      <Feedback error={resend.error} />
    </> : <p>Email delivery is unavailable on this installation.</p>}
    <SignOut keepPage={keepPage} />
    <Link className="text-link" to="/app">Open demo workspace <ArrowRight size={16} /></Link>
  </AccountCard>;
}

export function SignOut({ keepPage = false }: { keepPage?: boolean }) {
  const account = useAccount()!;
  const navigate = useNavigate();
  const signOut = useMutation({
    mutationFn: accountApi.logout,
    onSuccess: session => { account.update(session); if (!keepPage) navigate("/start", { replace: true }); }
  });
  return <>
    <Submit secondary onClick={() => signOut.mutate()} busy={signOut.isPending}><LogOut size={17} /> Sign out</Submit>
    <Feedback error={signOut.error} />
  </>;
}

function WorkspaceControls({ session }: { session: AccountSession }) {
  const { update } = useAccount()!;
  const navigate = useNavigate();
  const [target, setTarget] = useState(session.activeHouseholdId ?? "");
  const activate = useMutation({
    mutationFn: accountApi.activate,
    onSuccess: next => { update(next); navigate("/home"); }
  });
  const create = useMutation({
    mutationFn: accountApi.createHousehold,
    onSuccess: next => { update(next); navigate("/home"); }
  });
  const busy = create.isPending || activate.isPending;
  return <>
    {!!session.households.length && <form className="inline-form" onSubmit={event => {
      event.preventDefault();
      if (target && !busy) activate.mutate(target);
    }}>
      <label>Household<select value={target} onChange={event => setTarget(event.target.value)} required>
        <option value="">Choose a household</option>
        {session.households.map(household => <option key={household.id} value={household.id}>{household.name} · {title(household.role.toLowerCase())}</option>)}
      </select></label>
      <Submit busy={activate.isPending} disabled={create.isPending || !target || target === session.activeHouseholdId}>Switch household</Submit>
    </form>}
    <form className="inline-form" onSubmit={event => {
      const form = values(event);
      const name = String(form.get("name")).trim();
      if (name && !busy) create.mutate(name);
    }}>
      <label>Household name<input name="name" maxLength={120} required /></label>
      <Submit busy={create.isPending} disabled={activate.isPending}><Plus size={17} /> Create household</Submit>
    </form>
    <Feedback error={create.error || activate.error} />
  </>;
}

function InviteMember({ household }: { household: Household }) {
  const [copied, setCopied] = useState(false);
  const invite = useMutation({ gcTime: 0, mutationFn: (email: string) => accountApi.invite(household.id, email) });
  const data: Invitation | undefined = invite.data;
  const url = data ? new URL(`/join#token=${encodeURIComponent(data.token)}`, window.location.origin).href : "";
  return <section className="card page-card stack">
    <CardHeading title="Invite a member" description="Create a private link for one email address. Share it directly with the recipient." />
    <form className="inline-form" onSubmit={event => {
      const form = values(event);
      setCopied(false);
      invite.mutate(String(form.get("email")).trim());
    }}>
      <label>Invite email<input name="email" type="email" maxLength={320} required /></label>
      <Submit busy={invite.isPending}>Create invitation <ArrowRight size={17} /></Submit>
    </form>
    <Feedback error={invite.error} />
    {data && <div className="stack invite-result">
      <p role="status">Invitation for {data.email} expires {new Date(data.expiresAt).toLocaleString("en-IN")}.</p>
      <label htmlFor="invite-link">Invitation link</label>
      <input id="invite-link" className="invite-field" value={url} readOnly onFocus={event => event.target.select()} />
      <button className="button secondary" type="button" onClick={async () => {
        try { await navigator.clipboard.writeText(url); setCopied(true); }
        catch { document.querySelector<HTMLInputElement>("#invite-link")?.select(); }
      }}>{copied ? <Check size={17} /> : <Copy size={17} />} {copied ? "Link copied" : "Copy invitation link"}</button>
    </div>}
  </section>;
}

function saveJson(filename: string, payload: unknown) {
  const url = URL.createObjectURL(new Blob([JSON.stringify(payload, null, 2)], { type: "application/json" }));
  const link = document.createElement("a");
  link.href = url;
  link.download = filename;
  link.click();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}

function PreferencesCard() {
  const { key } = useWorkspace();
  const client = useQueryClient();
  const query = useWorkspacePreferences();
  const [inputError, setInputError] = useState<Error>();
  const update = useMutation({
    mutationFn: accountApi.savePreferences,
    onSuccess: preferences => client.setQueryData([...key, "preferences"], preferences)
  });
  function submit(event: FormEvent<HTMLFormElement>) {
    const form = values(event);
    setInputError(undefined);
    update.reset();
    const flags = [...new Set(String(form.get("allergens")).split(",").map(flag => flag.trim().toLowerCase()).filter(Boolean))];
    if (flags.length > 16 || flags.some(flag => flag.length > 32)) {
      setInputError(new Error("Enter up to 16 allergens with at most 32 characters each."));
      return;
    }
    const minutes = String(form.get("prep"));
    const preferences: AccountPreferences = {
      vegetarian: form.get("vegetarian") === "on", excludedAllergens: flags, maxPrepMinutes: minutes ? Number(minutes) : null
    };
    update.mutate(preferences);
  }
  return <section className="card page-card stack">
    <CardHeading title="Meal planning preferences" description="These are your defaults for new plans. Everyone in the household can choose their own preferences." />
    <Feedback busy={query.isPending} error={query.error} />
    {query.data && <form className="stack" onSubmit={submit}>
      <label className="check-label"><input type="checkbox" name="vegetarian" defaultChecked={query.data.vegetarian} /> Prefer vegetarian meals</label>
      <div className="inline-form">
        <label>Excluded allergens<input name="allergens" placeholder="e.g. dairy, peanuts" defaultValue={query.data.excludedAllergens.join(", ")} maxLength={672} /></label>
        <label>Prep limit (minutes)<input name="prep" type="number" min="5" max="120" defaultValue={query.data.maxPrepMinutes ?? undefined} /></label>
        <Submit busy={update.isPending}>Save preferences</Submit>
      </div>
      <Feedback error={inputError || update.error} />
      {update.isSuccess && <div className="status-box status-success" role="status"><Check size={17} /> Preferences saved.</div>}
    </form>}
  </section>;
}

export function HouseholdSettings() {
  const account = useAccount()!;
  const workspace = useWorkspace();
  const session = account.session!;
  const household = session.households.find(item => item.id === workspace.householdId)!;
  const members = useQuery({ queryKey: [...workspace.key, "members"], queryFn: () => accountApi.members(household.id) });
  const download = useMutation({
    mutationFn: async (kind: "personal" | "household") => {
      const payload = kind === "personal" ? await accountApi.export() : await workspace.api.exportDemo();
      saveJson(`intellicart-${kind}.json`, payload);
    }
  });
  const canInvite = household.role === "OWNER" || household.role === "MANAGER";
  return <>
    <PageHeading title="Household settings" description="Manage your workspace, its members and your signed-in account." />
    <div className="split-grid">
      <section className="card page-card stack">
        <CardHeading title="Your households" description="Switch workspaces to use a different household’s pantry and plans." />
        <WorkspaceControls session={session} />
      </section>
      <section className="card page-card stack">
        <CardHeading title="Account" />
        <dl className="summary"><div><dt>Name</dt><dd>{session.user?.displayName}</dd></div><div><dt>Email</dt><dd>{session.user?.email}</dd></div>
          {session.user?.emailVerified && <div><dt>Email status</dt><dd>Verified</dd></div>}
          <div><dt>Household role</dt><dd>{title(household.role.toLowerCase())}</dd></div></dl>
        <div className="submit-row"><SignOut /></div>
      </section>
    </div>
    <div className="split-grid">
      <section className="card page-card stack">
        <CardHeading title="Household members" />
        <Feedback busy={members.isPending} error={members.error} />
        {members.data && (members.data.length ? <ul className="line-items">{members.data.map(member =>
          <li key={member.userId}><strong>{member.displayName}</strong><span className="pill quiet">{title(member.role.toLowerCase())}</span></li>
        )}</ul> : <Empty>No members are visible.</Empty>)}
      </section>
      {canInvite && <InviteMember household={household} />}
    </div>
    <PreferencesCard />
    <section className="card page-card stack">
      <CardHeading title="Data and privacy" description="Download your personal account record or a snapshot of the household’s records." />
      <div className="submit-row">
        <Submit onClick={() => download.mutate("personal")} disabled={download.isPending} secondary><Download size={17} /> Export personal data</Submit>
        <Submit onClick={() => download.mutate("household")} disabled={download.isPending} secondary><ShieldCheck size={17} /> Export household data</Submit>
      </div>
      {download.isSuccess && <span role="status">Your export is ready.</span>}
      <Feedback error={download.error} />
      <Link className="text-link" to="/home/integration">Manage Swiggy connection <ArrowRight size={16} /></Link>
    </section>
  </>;
}
