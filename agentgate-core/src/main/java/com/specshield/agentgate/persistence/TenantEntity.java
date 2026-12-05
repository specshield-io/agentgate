package com.specshield.agentgate.persistence;

import com.specshield.agentgate.domain.Tenant;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;

@Entity
@Table(name = "tenants")
class TenantEntity {

    @Id
    @Column(name = "tenant_id")
    private UUID tenantId;

    private String name;

    protected TenantEntity() {}

    TenantEntity(Tenant tenant) {
        this.tenantId = tenant.id();
        this.name = tenant.name();
    }

    Tenant toDomain() {
        return new Tenant(tenantId, name);
    }
}
