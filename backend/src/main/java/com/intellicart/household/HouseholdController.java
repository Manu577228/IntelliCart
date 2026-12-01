package com.intellicart.household;

import static com.intellicart.household.HouseholdModels.*;

import com.intellicart.household.HouseholdAccess.HouseholdSummary;
import com.intellicart.identity.AccountModels.SessionView;
import com.intellicart.identity.AccountService;
import com.intellicart.identity.AccountSession;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("postgres")
@RequestMapping("/api/households")
class HouseholdController {
    private final HouseholdAccess access;
    private final HouseholdService households;
    private final AccountService accounts;

    HouseholdController(HouseholdAccess access, HouseholdService households, AccountService accounts) {
        this.access = access;
        this.households = households;
        this.accounts = accounts;
    }

    @ModelAttribute
    void responseHeaders(HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store, private");
    }

    @GetMapping
    List<HouseholdSummary> list(HttpSession session) {
        return access.list(access.requireUser(session));
    }

    @PostMapping
    SessionView create(HttpSession session, @Valid @RequestBody Name form) {
        UUID id = households.create(access.requireUser(session), form.name());
        AccountSession.selectHousehold(session, id);
        return accounts.view(session);
    }

    @PostMapping("/{id}/activate")
    SessionView activate(HttpSession session, @PathVariable UUID id) {
        access.requireMember(session, id);
        AccountSession.selectHousehold(session, id);
        return accounts.view(session);
    }

    @GetMapping("/{id}/members")
    List<MemberView> members(HttpSession session, @PathVariable UUID id) {
        access.requireMember(session, id);
        return households.members(id);
    }

    @PostMapping("/{id}/invitations")
    IssuedInvite invite(HttpSession session, @PathVariable UUID id, @Valid @RequestBody InviteRequest form) {
        return households.invite(access.requireManager(session, id), form.email());
    }

    @PostMapping("/invitations/accept")
    SessionView accept(HttpSession session, @Valid @RequestBody AcceptInvite form) {
        UUID household = households.accept(access.requireUser(session), form.token());
        AccountSession.selectHousehold(session, household);
        return accounts.view(session);
    }
}
