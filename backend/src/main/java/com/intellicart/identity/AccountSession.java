package com.intellicart.identity;

import jakarta.servlet.http.HttpSession;
import java.util.UUID;

public final class AccountSession {
    private static final String USER = AccountSession.class.getName() + ".user";
    private static final String HOUSEHOLD = AccountSession.class.getName() + ".household";

    private AccountSession() {}

    static boolean attached(HttpSession session) {
        return session != null && session.getAttribute(USER) != null;
    }

    static Principal principal(HttpSession session) {
        return session != null && session.getAttribute(USER) instanceof Principal principal ? principal : null;
    }

    public static UUID householdId(HttpSession session) {
        return session != null && session.getAttribute(HOUSEHOLD) instanceof UUID id ? id : null;
    }

    public static void selectHousehold(HttpSession session, UUID householdId) {
        if (householdId == null) {
            session.removeAttribute(HOUSEHOLD);
        } else {
            session.setAttribute(HOUSEHOLD, householdId);
        }
    }

    static void signIn(HttpSession session, AccountModels.SignedAccount account) {
        session.setAttribute(USER, new Principal(account.user().id(), account.version()));
    }

    record Principal(UUID userId, long version) implements java.io.Serializable {}
}
