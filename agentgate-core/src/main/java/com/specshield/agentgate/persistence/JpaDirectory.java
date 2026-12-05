package com.specshield.agentgate.persistence;

import com.specshield.agentgate.application.Directory;
import com.specshield.agentgate.domain.Technician;
import com.specshield.agentgate.domain.Tenant;
import com.specshield.agentgate.domain.User;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
class JpaDirectory implements Directory {

    private final TenantRepository tenants;
    private final UserRepository users;
    private final TechnicianRepository technicians;

    JpaDirectory(TenantRepository tenants, UserRepository users, TechnicianRepository technicians) {
        this.tenants = tenants;
        this.users = users;
        this.technicians = technicians;
    }

    @Override
    public boolean hasTenants() {
        return tenants.anyTenantExists();
    }

    @Override
    public void save(Tenant tenant) {
        tenants.save(new TenantEntity(tenant));
    }

    @Override
    public void save(User user) {
        users.save(new UserEntity(user));
    }

    @Override
    public void save(Technician technician) {
        technicians.save(new TechnicianEntity(technician));
    }

    @Override
    public Optional<Tenant> tenant(UUID tenantId) {
        return tenants.findByTenantId(tenantId).map(TenantEntity::toDomain);
    }

    @Override
    public Optional<User> user(UUID tenantId, UUID userId) {
        return users.findByTenantIdAndId(tenantId, userId).map(UserEntity::toDomain);
    }

    @Override
    public List<User> users(UUID tenantId) {
        return users.findByTenantIdOrderByDisplayNameAsc(tenantId).stream()
                .map(UserEntity::toDomain)
                .toList();
    }

    @Override
    public Optional<Technician> technician(UUID tenantId, UUID technicianId) {
        return technicians.findByTenantIdAndId(tenantId, technicianId).map(TechnicianEntity::toDomain);
    }

    @Override
    public List<Technician> technicians(UUID tenantId) {
        return technicians.findByTenantIdOrderByNameAsc(tenantId).stream()
                .map(TechnicianEntity::toDomain)
                .toList();
    }
}
