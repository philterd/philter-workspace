/*
 * Copyright 2026 Philterd, LLC.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 */
package ai.philterd.workspace.store;

import java.util.Collection;
import java.util.List;

/**
 * Reads what a list of documents is filtered and sorted by, without reading the documents' text. Filenames are
 * encrypted at rest (#70), so the database can neither search nor sort by them; the caller does, on these.
 */
public interface DocumentListingStore {

    /** A document's sortable fields, with its filename decrypted. */
    record Listing(String id, String batchId, String status, double riskScore, int priority, String filename) {
    }

    /**
     * Every document in one of {@code batchIds}, with one of {@code statuses}, and with none of
     * {@code excludedStatuses}, in no particular order. Each is null for no such condition. A document with no status
     * is in none of {@code statuses}, and is not excluded.
     */
    List<Listing> list(Collection<String> batchIds, Collection<String> statuses, Collection<String> excludedStatuses);
}
