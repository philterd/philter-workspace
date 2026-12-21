/*
 * Copyright 2026 Philterd, LLC.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 */
package ai.philterd.workspace.store.sqlite;

import ai.philterd.workspace.model.Document;
import ai.philterd.workspace.store.DocumentListingStore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

@Component
@ConditionalOnProperty(prefix = "philter-workspace", name = "store", havingValue = "sqlite")
public class SqliteDocumentListingStore implements DocumentListingStore {

    private static final List<String> FIELDS = List.of("batchId", "status", "riskScore", "priority", "filename");

    private final SqliteDocumentStore store;

    public SqliteDocumentListingStore(final SqliteDocumentStore store) {
        this.store = store;
    }

    @Override
    public List<Listing> list(final Collection<String> batchIds, final Collection<String> statuses,
                              final Collection<String> excludedStatuses) {
        final List<Where> conditions = new ArrayList<>();
        if (batchIds != null) conditions.add(Where.in("batchId", batchIds));
        if (statuses != null) conditions.add(Where.in("status", statuses));
        if (excludedStatuses != null) conditions.add(Where.notIn("status", excludedStatuses));
        return store.findFields(Document.class, Where.and(conditions), FIELDS).stream()
                .map(d -> new Listing(d.getId(), d.getBatchId(), d.getStatus(), d.getRiskScore(), d.getPriority(),
                        d.getFilename()))
                .toList();
    }
}
