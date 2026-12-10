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

import java.util.ArrayList;
import java.util.List;

/**
 * Finds the documents already imported from a place in a data source, so an import can skip them. That place, the
 * document's {@code sourceDocId}, is often the file's path or name and is encrypted at rest (#70), so documents are
 * found by its keyed hash. A document last saved before that has no hash and is found by the {@code sourceDocId} it
 * still holds in the clear.
 */
public final class ImportedDocuments {

    private final DocumentRepository documentRepository;
    private final SymmetricCipher cipher;

    public ImportedDocuments(final DocumentRepository documentRepository, final SymmetricCipher cipher) {
        this.documentRepository = documentRepository;
        this.cipher = cipher;
    }

    public boolean exist(final String sourceIndex, final String sourceDocId) {
        return documentRepository.existsBySourceIndexAndSourceDocIdKey(sourceIndex, key(sourceDocId))
                || documentRepository.existsBySourceIndexAndSourceDocId(sourceIndex, sourceDocId);
    }

    public List<Document> find(final String sourceIndex, final String sourceDocId) {
        final List<Document> found = new ArrayList<>(
                documentRepository.findBySourceIndexAndSourceDocIdKey(sourceIndex, key(sourceDocId)));
        found.addAll(documentRepository.findBySourceIndexAndSourceDocId(sourceIndex, sourceDocId));
        return found;
    }

    private String key(final String sourceDocId) {
        return PiiFieldEncryption.sourceDocIdKey(cipher, sourceDocId);
    }
}
