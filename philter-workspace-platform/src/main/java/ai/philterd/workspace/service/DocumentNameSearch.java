/*
 * Copyright 2026 Philterd, LLC.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 */
package ai.philterd.workspace.service;

import ai.philterd.workspace.model.Document;
import ai.philterd.workspace.repository.DocumentRepository;
import ai.philterd.workspace.store.DocumentListingStore;
import ai.philterd.workspace.store.DocumentListingStore.Listing;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Searches and sorts documents by filename. Filenames are encrypted at rest (#70), so this decrypts the name of every
 * document in the caller's scope and compares them here. Keeping a searchable form in the database, such as hashed
 * words, would show which documents share a word and would not match part of one. Only the page asked for is then read
 * in full.
 */
@Service
public class DocumentNameSearch {

    /** Ascending, with missing values first, as both stores sort them. */
    private static final Map<String, Comparator<Listing>> COMPARATORS = Map.of(
            "id", Comparator.comparing(Listing::id, nullsFirst()),
            "batchId", Comparator.comparing(Listing::batchId, nullsFirst()),
            "status", Comparator.comparing(Listing::status, nullsFirst()),
            "riskScore", Comparator.comparingDouble(Listing::riskScore),
            "priority", Comparator.comparingInt(Listing::priority),
            "filename", Comparator.comparing(Listing::filename, nullsFirst()));

    private final DocumentListingStore listings;
    private final DocumentRepository documentRepository;

    public DocumentNameSearch(final DocumentListingStore listings, final DocumentRepository documentRepository) {
        this.listings = listings;
        this.documentRepository = documentRepository;
    }

    /**
     * A page of the documents in scope whose filename contains {@code filename}, ignoring case, or of all of them when
     * it is empty. The scope is as {@link DocumentListingStore#list} takes it.
     */
    public Page<Document> find(final Collection<String> batchIds, final Collection<String> statuses,
                               final Collection<String> excludedStatuses, final String filename,
                               final Pageable pageable) {
        final String wanted = fold(filename);
        final List<String> ids = listings.list(batchIds, statuses, excludedStatuses).stream()
                .filter(l -> wanted.isEmpty() || fold(l.filename()).contains(wanted))
                .sorted(comparator(pageable.getSort()))
                .map(Listing::id)
                .toList();
        final List<String> pageIds = ids.stream().skip(pageable.getOffset()).limit(pageable.getPageSize()).toList();
        if (pageIds.isEmpty()) {
            return new PageImpl<>(List.of(), pageable, ids.size());
        }
        final Map<String, Document> byId = new HashMap<>();
        for (Document d : documentRepository.findAllById(pageIds)) {
            byId.put(d.getId(), d);
        }
        // A document deleted since it was listed is left out.
        return new PageImpl<>(pageIds.stream().map(byId::get).filter(Objects::nonNull).toList(), pageable, ids.size());
    }

    /** The id of the batch's first document by filename among those with one of {@code statuses}. */
    public Optional<String> firstByFilename(final String batchId, final Collection<String> statuses) {
        return listings.list(List.of(batchId), statuses, null).stream()
                .min(comparator(Sort.by("filename")))
                .map(Listing::id);
    }

    /** The order {@code sort} asks for, then by id, so equal documents keep their places from page to page. */
    private static Comparator<Listing> comparator(final Sort sort) {
        Comparator<Listing> all = null;
        for (Sort.Order order : sort) {
            final Comparator<Listing> field = COMPARATORS.get(order.getProperty());
            if (field == null) {
                throw new IllegalArgumentException("Documents cannot be sorted by " + order.getProperty() + " here.");
            }
            final Comparator<Listing> next = order.isAscending() ? field : field.reversed();
            all = all == null ? next : all.thenComparing(next);
        }
        return all == null ? COMPARATORS.get("id") : all.thenComparing(COMPARATORS.get("id"));
    }

    private static Comparator<String> nullsFirst() {
        return Comparator.nullsFirst(Comparator.naturalOrder());
    }

    private static String fold(final String name) {
        return name == null ? "" : name.toLowerCase(Locale.ROOT);
    }
}
