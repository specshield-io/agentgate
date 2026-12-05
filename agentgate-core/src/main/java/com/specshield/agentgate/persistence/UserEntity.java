package com.specshield.agentgate.persistence;

import com.specshield.agentgate.domain.Role;
import com.specshield.agentgate.domain.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;

@Entity
@Table(name = "users")
class UserEntity {

    @Id
    private UUID id;

    @Column(name = "tenant_id")
    private UUID tenantId;

    @Column(name = "display_name")
    private String displayName;

    @Enumerated(EnumType.STRING)
    private Role role;

    protected UserEntity() {}

    UserEntity(User user) {
        this.id = user.id();
        this.tenantId = user.tenantId();
        this.displayName = user.displayName();
        this.role = user.role();
    }

    User toDomain() {
        return new User(id, tenantId, displayName, role);
    }
}
