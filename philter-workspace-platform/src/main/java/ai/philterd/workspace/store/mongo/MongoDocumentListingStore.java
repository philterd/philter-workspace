/*
 * Copyright 2026 Philterd, LLC.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 */
package ai.philterd.workspace.store.mongo;

import ai.philterd.workspace.model.Document;
import ai.philterd.workspace.store.DocumentListingStore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.mongodb.core.MongoOperations;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

@Component
@ConditionalOnProperty(prefix = "philter-workspace", name = "store", havingValue = "mongodb", matchIfMissing = true)
public class MongoDocumentListingStore implements DocumentListingStore {

    private final MongoOperations mongoOperations;

    public MongoDocumentListingStore(final MongoOperations mongoOperations) {
        this.mongoOperations = mongoOperations;
    }

    @Override
    public List<Listing> list(final Collection<String> batchIds, final Collection<String> statuses,
                              final Collection<String> excludedStatuses) {
        final List<Criteria> conditions = new ArrayList<>();
        if (batchIds != null) conditions.add(Criteria.where("batchId").in(batchIds));
        if (statuses != null) conditions.add(Criteria.where("status").in(statuses));
        if (excludedStatuses != null) conditions.add(Criteria.where("status").nin(excludedStatuses));
        final Query query = new Query();
        if (!conditions.isEmpty()) {
            query.addCriteria(new Criteria().andOperator(conditions));
        }
        query.fields().include("batchId", "status", "riskScore", "priority", "filename");
        return mongoOperations.find(query, Document.class).stream()
                .map(d -> new Listing(d.getId(), d.getBatchId(), d.getStatus(), d.getRiskScore(), d.getPriority(),
                        d.getFilename()))
                .toList();
    }
}
