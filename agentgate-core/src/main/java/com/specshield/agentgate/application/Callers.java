package com.specshield.agentgate.application;

import com.specshield.agentgate.domain.Actor;
import com.specshield.agentgate.domain.User;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Turns an authenticated {@link Caller} into a domain {@link Actor} with the role the directory holds for the user. */
@Service
public class Callers {

    private final Directory directory;

    public Callers(Directory directory) {
        this.directory = directory;
    }

    @Transactional(readOnly = true)
    public Actor actorFor(Caller caller) {
        User user = directory.user(caller.tenantId(), caller.userId()).orElseThrow(UnknownCallerException::new);
        return new Actor(
                caller.type(), caller.tenantId(), caller.userId(), user.role(), caller.clientId(), caller.scopes());
    }
}
