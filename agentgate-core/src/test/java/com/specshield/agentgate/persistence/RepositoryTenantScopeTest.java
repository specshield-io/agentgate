package com.specshield.agentgate.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.repository.Repository;

/**
 * Row-level tenant filtering lives in the repositories: every query method takes the tenant id as its first argument,
 * and no repository inherits the unscoped CRUD methods ({@code findById}, {@code findAll}, {@code deleteAll}).
 */
class RepositoryTenantScopeTest {

    static final List<Class<?>> REPOSITORIES = List.of(
            TenantRepository.class,
            UserRepository.class,
            TechnicianRepository.class,
            TicketRepository.class,
            ApprovalRepository.class,
            AuditEventRepository.class,
            CommentRepository.class);

    /** Writes carry the tenant inside the entity; anyTenantExists is the seed check. */
    static final List<String> NOT_QUERIES = List.of("save", "flush", "anyTenantExists");

    @Test
    @DisplayName("every repository query takes the tenant id first")
    void everyQueryTakesTenantId() {
        for (Class<?> repository : REPOSITORIES) {
            for (Method method : repository.getDeclaredMethods()) {
                if (NOT_QUERIES.contains(method.getName())) {
                    continue;
                }
                assertThat(method.getParameterCount())
                        .as(repository.getSimpleName() + "." + method.getName())
                        .isPositive();
                assertThat(method.getParameterTypes()[0])
                        .as(repository.getSimpleName() + "." + method.getName() + " first parameter")
                        .isEqualTo(UUID.class);
                assertThat(method.getName())
                        .as(repository.getSimpleName() + "." + method.getName())
                        .startsWith("findByTenantId");
            }
        }
    }

    @Test
    @DisplayName("repositories extend only the bare Repository interface, so unscoped CRUD methods do not exist")
    void noInheritedCrud() {
        for (Class<?> repository : REPOSITORIES) {
            assertThat(repository.getInterfaces()).containsExactly(Repository.class);
        }
    }
}
