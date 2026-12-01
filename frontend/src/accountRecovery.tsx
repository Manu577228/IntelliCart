import { useState, type FormEvent } from "react";
import { useMutation } from "@tanstack/react-query";
import { ArrowLeft, ArrowRight, KeyRound, MailCheck } from "lucide-react";
import { Link, useLocation, useNavigate } from "react-router-dom";
import { AccountCard, AccountUnavailable, useAccount } from "./account";
import { accountApi } from "./api";
import { Feedback, Submit, values } from "./ui";

const tokenPattern = /^[A-Za-z0-9_-]{43}$/;
const linkToken = (hash: string) => new URLSearchParams(hash.slice(1)).get("token") || "";

export function VerifyEmailView() {
  const account = useAccount()!;
  const location = useLocation();
  const navigate = useNavigate();
  const token = linkToken(location.hash);
  const complete = useMutation({
    gcTime: 0,
    mutationFn: () => accountApi.completeEmailVerification(token),
    onSuccess: session => {
      account.update(session);
      navigate("/verify-email", { replace: true, state: { verified: true } });
    }
  });
  if (account.loading || account.error || !account.session?.enabled) return <AccountUnavailable {...account} />;
  if (location.state?.verified === true) {
    const destination = account.session.user?.emailVerified ? "/home" : "/start";
    return <AccountCard title="Email verified" icon={<MailCheck size={23} />}
      description="Your email address is confirmed.">
      <Link className="button primary" to={destination}>{destination === "/home" ? "Continue to household" : "Sign in"} <ArrowRight size={17} /></Link>
    </AccountCard>;
  }
  return <AccountCard title="Verify your email" icon={<MailCheck size={23} />}
    description={tokenPattern.test(token) ? "Confirm the email address associated with this verification link." : "Open the complete link sent to your email address."}>
    {tokenPattern.test(token) && <Submit onClick={() => complete.mutate()} busy={complete.isPending}>Confirm email address <ArrowRight size={17} /></Submit>}
    <Feedback error={complete.error} />
    <Link className="text-link" to="/start"><ArrowLeft size={16} /> Return to sign in</Link>
  </AccountCard>;
}

export function PasswordRecoveryView() {
  const account = useAccount()!;
  const location = useLocation();
  const navigate = useNavigate();
  const token = linkToken(location.hash);
  const [error, setError] = useState<Error>();
  const request = useMutation({ gcTime: 0, mutationFn: accountApi.requestPasswordRecovery });
  const complete = useMutation({
    gcTime: 0,
    mutationFn: (password: string) => accountApi.completePasswordRecovery(token, password),
    onSuccess: session => {
      account.update(session);
      navigate("/recover-password", { replace: true, state: { passwordChanged: true } });
    }
  });
  function submit(event: FormEvent<HTMLFormElement>) {
    const form = values(event);
    setError(undefined);
    const password = String(form.get("password"));
    if (password !== String(form.get("confirm"))) {
      setError(new Error("The two passwords must match."));
      return;
    }
    complete.mutate(password);
  }
  if (account.loading || account.error || !account.session?.enabled) return <AccountUnavailable {...account} />;
  if (location.state?.passwordChanged === true) return <AccountCard title="Password updated" icon={<KeyRound size={23} />}
    description="Sign in again with your new password.">
    <Link className="button primary" to="/start">Sign in <ArrowRight size={17} /></Link>
  </AccountCard>;
  if (location.hash) return <AccountCard title="Choose a new password" icon={<KeyRound size={23} />}
    description={tokenPattern.test(token) ? "Choose a new password for your IntelliCart account." : "Open the complete password reset link or request a new one."}>
    {tokenPattern.test(token) && <form className="stack" onSubmit={submit}>
      <label>New password<input name="password" type="password" autoComplete="new-password" minLength={12} maxLength={160} required aria-describedby="recovery-password-note" /></label>
      <label>Confirm new password<input name="confirm" type="password" autoComplete="new-password" minLength={12} maxLength={160} required /></label>
      <small className="muted" id="recovery-password-note">Use at least 12 characters.</small>
      <Feedback error={error || complete.error} />
      <Submit busy={complete.isPending}>Update password <ArrowRight size={17} /></Submit>
    </form>}
    {account.session.emailDeliveryEnabled && <Link className="text-link" to="/recover-password">Request a new link</Link>}
    <Link className="text-link" to="/start"><ArrowLeft size={16} /> Return to sign in</Link>
  </AccountCard>;
  return <AccountCard title="Reset your password" icon={<KeyRound size={23} />}
    description={account.session.emailDeliveryEnabled ? "Enter the email address used for your IntelliCart account." : "Password reset by email is unavailable on this installation."}>
    {account.session.emailDeliveryEnabled && (request.isSuccess
      ? <p className="status-box status-success" role="status">If an account uses this address, a reset link will be sent.</p>
      : <form className="stack" onSubmit={event => { const form = values(event); request.mutate(String(form.get("email")).trim()); }}>
        <label>Email<input name="email" type="email" maxLength={320} autoComplete="email" required /></label>
        <Feedback error={request.error} />
        <Submit busy={request.isPending}>Send password reset link <ArrowRight size={17} /></Submit>
      </form>)}
    <Link className="text-link" to="/start"><ArrowLeft size={16} /> Return to sign in</Link>
  </AccountCard>;
}
