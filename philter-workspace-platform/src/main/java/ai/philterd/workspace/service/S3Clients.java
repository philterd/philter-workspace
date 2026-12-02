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

import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3ClientBuilder;

import java.net.URI;

/**
 * Builds the S3 clients for S3 data sources and S3 destinations, against Amazon S3 or, with an endpoint, any
 * S3-compatible store (MinIO, Cloudflare R2, Backblaze B2, ...).
 */
final class S3Clients {

    static final Region DEFAULT_REGION = Region.US_EAST_1;

    private S3Clients() {
    }

    /**
     * A client with the static credentials when both are given, otherwise the ambient AWS credentials chain. A blank
     * {@code endpoint} means Amazon S3. Otherwise every request's host is checked against {@code hostAllowList} just
     * before it is sent (#73), so callers should also check the endpoint up front for a clear error.
     */
    static S3Client build(final String accessKey, final String secretKey, final String endpoint,
                          final DataSourceHostAllowList hostAllowList) {
        final boolean hasEndpointOverride = hasEndpoint(endpoint);
        final S3ClientBuilder b = S3Client.builder()
                .region(DEFAULT_REGION)
                .credentialsProvider(credentialsFor(accessKey, secretKey))
                // Cross-region access only makes sense against real AWS. With an endpoint it triggers a
                // region-discovery HeadBucket probe whose response S3-compatible stores don't fully match; against
                // MinIO, ListObjectsV2 then returned no objects. Off with an endpoint, on for Amazon S3.
                .crossRegionAccessEnabled(!hasEndpointOverride);
        if (hasEndpointOverride) {
            // S3-compatible stores need path-style addressing: virtual-hosted bucket names don't resolve against
            // arbitrary hosts.
            b.endpointOverride(URI.create(endpoint.trim()))
                    .forcePathStyle(true)
                    .overrideConfiguration(o -> o.addExecutionInterceptor(
                            new S3IngestJobService.AllowListInterceptor(hostAllowList)));
        }
        return b.build();
    }

    static boolean hasEndpoint(final String endpoint) {
        return endpoint != null && !endpoint.isBlank();
    }

    private static AwsCredentialsProvider credentialsFor(final String accessKey, final String secretKey) {
        if (accessKey != null && !accessKey.isEmpty() && secretKey != null && !secretKey.isEmpty()) {
            return StaticCredentialsProvider.create(AwsBasicCredentials.create(accessKey, secretKey));
        }
        return DefaultCredentialsProvider.create();
    }
}
