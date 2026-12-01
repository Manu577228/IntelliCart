// @vitest-environment jsdom
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { MemoryRouter, useLocation } from "react-router-dom";
import { afterEach, describe, expect, it, vi } from "vitest";
import { accountApi, type AccountSession } from "./api";
import { App } from "./shell";

afterEach(() => { cleanup(); vi.restoreAllMocks(); });

const anonymous: AccountSession = { enabled: true, emailDeliveryEnabled: false, emailVerificationRequired: false, user: null, activeHouseholdId: null, households: [] };
function CurrentLocation() {
  const location = useLocation();
  return <output aria-label="Current app URL">{location.pathname}{location.hash}</output>;
}

function open(path: string) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(<QueryClientProvider client={client}><MemoryRouter initialEntries={[path]}><App /><CurrentLocation /></MemoryRouter></QueryClientProvider>);
}

describe("private account routes", () => {
  it("directs signed-out dashboard visitors to sign in with a demo option", async () => {
    vi.spyOn(accountApi, "session").mockResolvedValue(anonymous);
    open("/home/pantry");
    await screen.findByRole("heading", { name: "Sign in to IntelliCart" });
    expect(screen.getByRole("link", { name: "Explore the demo" }).getAttribute("href")).toBe("/app");
  });

  it("takes a new user to household setup after successful registration", async () => {
    vi.spyOn(accountApi, "session").mockResolvedValue(anonymous);
    const registered = vi.spyOn(accountApi, "register").mockResolvedValue({
      ...anonymous, user: { id: "new-account", email: "new@example.test", displayName: "New Account", emailVerified: false }
    });
    open("/start");
    fireEvent.click(await screen.findByRole("button", { name: "Create an account" }));
    fireEvent.change(screen.getByLabelText("Display name"), { target: { value: "New Account" } });
    fireEvent.change(screen.getByLabelText("Email"), { target: { value: "new@example.test" } });
    fireEvent.change(screen.getByLabelText("Password"), { target: { value: "sample-test-password" } });
    fireEvent.click(screen.getByRole("button", { name: "Create account" }));
    await screen.findByRole("heading", { name: "Set up your household" });
    expect(registered.mock.calls[0]?.[0]).toMatchObject({ email: "new@example.test", displayName: "New Account" });
  });
});

const policies = { ...anonymous, emailDeliveryEnabled: true, emailVerificationRequired: true };
const token = "a".repeat(43);

describe("account email verification and password recovery", () => {
  it("gates a pending account and lets the owner resend their verification mail", async () => {
    vi.spyOn(accountApi, "session").mockResolvedValue({
      ...policies, user: { id: "pending-account", email: "new@example.test", displayName: "New Account", emailVerified: false }
    });
    const resend = vi.spyOn(accountApi, "requestEmailVerification").mockResolvedValue({ accepted: true });
    open("/home");
    await screen.findByRole("heading", { name: "Verify your email" });
    expect(screen.queryByRole("button", { name: "Create household" })).toBeNull();
    fireEvent.click(screen.getByRole("button", { name: "Resend verification email" }));
    await screen.findByText("Verification email requested.");
    expect(resend).toHaveBeenCalledOnce();
  });

  it("redeems a verification fragment only after consent and removes it on success", async () => {
    vi.spyOn(accountApi, "session").mockResolvedValue(policies);
    const complete = vi.spyOn(accountApi, "completeEmailVerification").mockResolvedValue(policies);
    open(`/verify-email#token=${token}`);
    const confirm = await screen.findByRole("button", { name: "Confirm email address" });
    expect(complete).not.toHaveBeenCalled();
    fireEvent.click(confirm);
    await screen.findByRole("heading", { name: "Email verified" });
    expect(complete.mock.calls[0]?.[0]).toBe(token);
    expect(screen.getByLabelText("Current app URL").textContent).toBe("/verify-email");
    expect(screen.getByRole("link", { name: "Sign in" }).getAttribute("href")).toBe("/start");
  });

  it("gives the generic response after asking for a password reset link", async () => {
    vi.spyOn(accountApi, "session").mockResolvedValue(policies);
    const request = vi.spyOn(accountApi, "requestPasswordRecovery").mockResolvedValue({ accepted: true });
    open("/start");
    fireEvent.click(await screen.findByRole("link", { name: "Forgot your password?" }));
    fireEvent.change(await screen.findByRole("textbox", { name: "Email" }), { target: { value: "unknown@example.test" } });
    fireEvent.click(screen.getByRole("button", { name: "Send password reset link" }));
    await screen.findByText("If an account uses this address, a reset link will be sent.");
    expect(request.mock.calls[0]?.[0]).toBe("unknown@example.test");
  });

  it("redeems a recovery fragment only with matching passwords and returns to sign in", async () => {
    vi.spyOn(accountApi, "session").mockResolvedValue(policies);
    const complete = vi.spyOn(accountApi, "completePasswordRecovery").mockResolvedValue(policies);
    open(`/recover-password#token=${token}`);
    fireEvent.change(await screen.findByLabelText("New password", { exact: true }), { target: { value: "replacement-passphrase" } });
    fireEvent.change(screen.getByLabelText("Confirm new password"), { target: { value: "different-passphrase" } });
    fireEvent.click(screen.getByRole("button", { name: "Update password" }));
    await screen.findByText("The two passwords must match.");
    expect(complete).not.toHaveBeenCalled();
    fireEvent.change(screen.getByLabelText("Confirm new password"), { target: { value: "replacement-passphrase" } });
    fireEvent.click(screen.getByRole("button", { name: "Update password" }));
    await screen.findByRole("heading", { name: "Password updated" });
    expect(complete.mock.calls[0]?.slice(0, 2)).toEqual([token, "replacement-passphrase"]);
    expect(screen.getByLabelText("Current app URL").textContent).toBe("/recover-password");
  });
});
