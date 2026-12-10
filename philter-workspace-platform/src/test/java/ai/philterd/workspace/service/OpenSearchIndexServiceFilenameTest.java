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
import ai.philterd.workspace.model.GeneralSettings;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** A document's filename is encrypted in the OpenSearch index and shown decrypted with a hit (#70). */
class OpenSearchIndexServiceFilenameTest {

    private static final SymmetricCipher CIPHER =
            new SymmetricCipher(Base64.getEncoder().encodeToString(new byte[32]));

    private final AtomicReference<String> indexed = new AtomicReference<>();
    private volatile String searchResponse = "{}";
    private HttpServer server;
    private OpenSearchIndexService service;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            final String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            if ("PUT".equals(exchange.getRequestMethod())) {
                indexed.set(body);
            }
            final byte[] response = searchResponse.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
        final GeneralSettings settings = new GeneralSettings();
        settings.setFullTextSearchEnabled(true);
        settings.setOpensearchEndpoint("http://127.0.0.1:" + server.getAddress().getPort());
        final GeneralSettingsService generalSettings = mock(GeneralSettingsService.class);
        when(generalSettings.load()).thenReturn(settings);
        service = new OpenSearchIndexService(generalSettings, CIPHER);
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void theIndexHoldsTheFilenameEncryptedAndAHitShowsIt() {
        final Document d = new Document();
        d.setId("d1");
        d.setBatchId("b1");
        d.setStatus("REVIEW_REQUIRED");
        d.setFilename("roe-v-smith.pdf");
        d.setOriginalText("The complaint");
        service.indexDocument(d);

        assertFalse(indexed.get().contains("roe-v-smith"), indexed.get());
        assertTrue(indexed.get().contains("enc:v1:"), indexed.get());

        // That document, one indexed before filenames were encrypted, and one encrypted under another key.
        searchResponse = "{\"hits\":{\"total\":{\"value\":3},\"hits\":["
                + "{\"_id\":\"d1\",\"_source\":" + indexed.get() + "},"
                + "{\"_id\":\"d2\",\"_source\":{\"filename\":\"older.pdf\"}},"
                + "{\"_id\":\"d3\",\"_source\":{\"filename\":\"enc:v1:aGVsbG8gd29ybGQ=\"}}]}}";
        for (DocumentSearchService.SearchResults results : java.util.List.of(
                service.search("complaint", 0, 10, null), service.findSimilar("d0", "b1", 10))) {
            assertEquals(java.util.List.of("roe-v-smith.pdf", "older.pdf", PiiFieldEncryption.UNDECRYPTABLE),
                    results.hits().stream().map(DocumentSearchService.SearchHit::filename).toList());
        }
    }
}
