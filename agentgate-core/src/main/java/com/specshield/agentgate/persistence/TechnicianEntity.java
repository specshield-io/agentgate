package com.specshield.agentgate.persistence;

import com.specshield.agentgate.domain.Technician;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.Arrays;
import java.util.Set;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "technicians")
class TechnicianEntity {

    @Id
    private UUID id;

    @Column(name = "tenant_id")
    private UUID tenantId;

    private String name;

    @JdbcTypeCode(SqlTypes.ARRAY)
    private String[] skills;

    private String region;

    protected TechnicianEntity() {}

    TechnicianEntity(Technician technician) {
        this.id = technician.id();
        this.tenantId = technician.tenantId();
        this.name = technician.name();
        this.skills = technician.skills().stream().sorted().toArray(String[]::new);
        this.region = technician.region();
    }

    Technician toDomain() {
        return new Technician(id, tenantId, name, Set.copyOf(Arrays.asList(skills)), region);
    }
}
