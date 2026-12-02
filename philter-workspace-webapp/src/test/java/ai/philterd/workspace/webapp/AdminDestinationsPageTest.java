/*
 * Copyright 2026 Philterd, LLC.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 */
package ai.philterd.workspace.webapp;

import ai.philterd.workspace.model.S3Destination;
import ai.philterd.workspace.service.AuditLogService;
import ai.philterd.workspace.service.DataSourceHostAllowList;
import ai.philterd.workspace.service.LocalDirectoryRoots;
import ai.philterd.workspace.service.SymmetricCipher;
import ai.philterd.workspace.webapp.controllers.AdminDestinationController;
import ai.philterd.workspace.webapp.security.SecurityConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static ai.philterd.workspace.webapp.SignedIn.signedIn;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The S3 destinations table and edit buttons show each destination's endpoint, or Amazon S3 without one (#96). */
@WebMvcTest(controllers = AdminDestinationController.class)
@Import(SecurityConfig.class)
class AdminDestinationsPageTest extends WebMvcSliceMocks {

    @Autowired private MockMvc mockMvc;
    @MockitoBean private AuditLogService auditLogService;
    @MockitoBean private SymmetricCipher cipher;
    @MockitoBean private DataSourceHostAllowList hostAllowList;
    @MockitoBean private LocalDirectoryRoots localDirectoryRoots;

    private static S3Destination destination(final String id, final String name, final String endpoint) {
        final S3Destination d = new S3Destination();
        d.setId(id);
        d.setName(name);
        d.setEndpoint(endpoint);
        d.setBucketName("bucket");
        d.setBucketKey("k/");
        return d;
    }

    @Test
    void eachS3DestinationShowsItsEndpointOrAmazonS3() throws Exception {
        when(localDirectoryDestinationRepository.findAll(any(Pageable.class))).thenReturn(new PageImpl<>(List.of()));
        when(s3DestinationRepository.findAll(any(Pageable.class))).thenReturn(new PageImpl<>(List.of(
                destination("s1", "aws-archive", null),
                destination("s2", "minio-archive", "http://minio:9000"))));

        final String html = mockMvc.perform(get("/admin/destinations").with(signedIn("boss", "ADMIN")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString().replaceAll("\\s+", " ");

        assertTrue(html.contains(">Amazon S3</td>"), "a destination without an endpoint reads Amazon S3");
        assertTrue(html.contains(">http://minio:9000</td>"), html);
        assertTrue(html.contains("data-dest-endpoint=\"http://minio:9000\""), "the edit button carries the endpoint");
        // The edit form is filled from data-dest-endpoint, so a missing endpoint must not render as the text "null".
        assertFalse(html.contains("data-dest-endpoint=\"null\""), html);
        assertTrue(html.contains("id=\"s3Endpoint\" name=\"endpoint\""), "the add form has the endpoint field");
        assertTrue(html.contains("id=\"s3EditEndpoint\" name=\"endpoint\""), "the edit form has the endpoint field");
        assertFalse(html.contains("Works with any S3-compatible storage"), "the old text is gone");
    }
}
