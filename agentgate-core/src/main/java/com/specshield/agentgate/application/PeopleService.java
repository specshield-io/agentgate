package com.specshield.agentgate.application;

import com.specshield.agentgate.domain.Actor;
import com.specshield.agentgate.domain.NotPermittedException;
import com.specshield.agentgate.domain.Tenant;
import com.specshield.agentgate.domain.TicketPolicy;
import com.specshield.agentgate.domain.User;
import java.util.Comparator;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Who the caller is, and the people of their tenant (names and roles, so screens can show who did what). */
@Service
public class PeopleService {

    /** The caller's own record and company. */
    public record Me(User user, Tenant tenant) {}

    private final Directory directory;

    public PeopleService(Directory directory) {
        this.directory = directory;
    }

    @Transactional(readOnly = true)
    public Me me(Actor actor) {
        User user = directory.user(actor.tenantId(), actor.userId()).orElseThrow(UnknownCallerException::new);
        Tenant tenant = directory.tenant(actor.tenantId()).orElseThrow(UnknownCallerException::new);
        return new Me(user, tenant);
    }

    @Transactional(readOnly = true)
    public List<User> people(Actor actor) {
        if (!TicketPolicy.canSeeColleagues(actor)) {
            throw new NotPermittedException("only staff and supervisors see the list of people");
        }
        return directory.users(actor.tenantId()).stream()
                .sorted(Comparator.comparing(User::role).thenComparing(User::displayName))
                .toList();
    }
}
