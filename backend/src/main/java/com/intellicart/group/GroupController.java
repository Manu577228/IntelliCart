package com.intellicart.group;

import static com.intellicart.group.GroupModels.*;

import com.intellicart.household.HouseholdAccess;
import com.intellicart.identity.AccountModels.Preferences;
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
@RequestMapping("/api/households/{id}/groups")
class GroupController {
    private final HouseholdAccess access;
    private final GroupService groups;

    GroupController(HouseholdAccess access, GroupService groups) {
        this.access = access;
        this.groups = groups;
    }

    @ModelAttribute
    void responseHeaders(HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store, private");
    }

    @GetMapping
    List<GroupView> list(HttpSession session, @PathVariable UUID id) {
        return groups.list(access.requireMember(session, id));
    }

    @PostMapping
    GroupView create(HttpSession session, @PathVariable UUID id, @Valid @RequestBody Name form) {
        return groups.create(access.requireMember(session, id), form.name());
    }

    @GetMapping("/{groupId}")
    GroupView get(HttpSession session, @PathVariable UUID id, @PathVariable UUID groupId) {
        return groups.get(access.requireMember(session, id), groupId);
    }

    @PostMapping("/{groupId}/rename")
    GroupView rename(HttpSession session, @PathVariable UUID id, @PathVariable UUID groupId,
                     @Valid @RequestBody Name form) {
        return groups.rename(access.requireMember(session, id), groupId, form.name());
    }

    @PostMapping("/{groupId}/preferences")
    GroupView savePreferences(HttpSession session, @PathVariable UUID id, @PathVariable UUID groupId,
                              @Valid @RequestBody Preferences form) {
        return groups.savePreferences(access.requireMember(session, id), groupId, form);
    }

    @PostMapping("/{groupId}/preferences/remove")
    GroupView removePreferences(HttpSession session, @PathVariable UUID id, @PathVariable UUID groupId) {
        return groups.removePreferences(access.requireMember(session, id), groupId);
    }

    @PostMapping("/{groupId}/settle")
    GroupView settle(HttpSession session, @PathVariable UUID id, @PathVariable UUID groupId,
                     @Valid @RequestBody SettlementRequest form) {
        return groups.settle(access.requireMember(session, id), groupId, form);
    }
}
