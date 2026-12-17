package com.miscobros.casefile.application;

import com.miscobros.casefile.persistence.CaseFileRepository;
import com.miscobros.security.CurrentIdentity;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Enforces the same organization boundary for details, PDFs and every mutation. */
@Component
public class CaseFileAccess {
    private final CaseFileRepository repository;
    private final CurrentIdentity identity;

    public CaseFileAccess(CaseFileRepository repository, CurrentIdentity identity) {
        this.repository = repository;
        this.identity = identity;
    }

    public void requireOwned(UUID id) {
        if (!repository.belongsToOrganization(id, identity.current().organizationId())) {
            // Do not reveal whether an identifier belongs to another organization.
            throw new CaseFileQueryService.CaseFileNotFoundException();
        }
    }
}
