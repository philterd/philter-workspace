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

import ai.philterd.workspace.model.S3Destination;
import ai.philterd.workspace.store.mongo.DockerRequirement;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Object;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * S3 destinations with an endpoint (#96), against a real MinIO server: the delivery and export writes, the Test
 * button, and the allow-list, checked up front and before each request. Needs Docker; runs in {@code mvn verify}.
 *
 * <p>The image is Bitnami's archived MinIO build, pinned: MinIO no longer publishes {@code minio/minio} images.
 */
class S3DestinationMinioIT {

    private static final String IMAGE = "bitnamilegacy/minio:2025.7.23-debian-12-r5";
    private static final String USER = "workspace-test";
    private static final String PASSWORD = "workspace-test-secret";
    private static final String BUCKET = "redacted";

    private static GenericContainer<?> minio;
    private static String endpoint;
    private static DataSourceHostAllowList allowingMinio;
    private static S3Client admin;

    @BeforeAll
    static void start() {
        DockerRequirement.require("the MinIO S3 destination tests");
        minio = new GenericContainer<>(IMAGE)
                .withExposedPorts(9000)
                .withEnv("MINIO_ROOT_USER", USER)
                .withEnv("MINIO_ROOT_PASSWORD", PASSWORD)
                .waitingFor(Wait.forHttp("/minio/health/live").forPort(9000).forStatusCode(200));
        minio.start();
        endpoint = "http://" + minio.getHost() + ":" + minio.getMappedPort(9000);
        // MinIO is on a private address here, which the allow-list refuses unless its host is listed.
        allowingMinio = new DataSourceHostAllowList(minio.getHost());
        admin = S3Clients.build(USER, PASSWORD, endpoint, allowingMinio);
        admin.createBucket(b -> b.bucket(BUCKET));
    }

    @AfterAll
    static void stop() {
        if (admin != null) admin.close();
        if (minio != null) minio.stop();
    }

    private static SymmetricCipher cipher() {
        final SymmetricCipher cipher = mock(SymmetricCipher.class);
        when(cipher.decrypt("enc-user")).thenReturn(USER);
        when(cipher.decrypt("enc-password")).thenReturn(PASSWORD);
        return cipher;
    }

    private static S3Destination destination(final String bucketKey) {
        final S3Destination d = new S3Destination();
        d.setName("minio");
        d.setEndpoint(endpoint);
        d.setBucketName(BUCKET);
        d.setBucketKey(bucketKey);
        d.setEncryptedAccessKey("enc-user");
        d.setEncryptedSecretKey("enc-password");
        return d;
    }

    private static DestinationWriter writer(final DataSourceHostAllowList allowList) {
        return new DestinationWriter(cipher(), new LocalDirectoryRoots(System.getProperty("java.io.tmpdir")), allowList);
    }

    private static String read(final String key) {
        return admin.getObjectAsBytes(b -> b.bucket(BUCKET).key(key)).asString(StandardCharsets.UTF_8);
    }

    private static List<String> keysUnder(final String prefix) {
        return admin.listObjectsV2(ListObjectsV2Request.builder().bucket(BUCKET).prefix(prefix).build())
                .contents().stream().map(S3Object::key).toList();
    }

    @Test
    void aDeliveryIsWrittenUnderTheBucketKey() {
        final DestinationWriter.Result result = writer(allowingMinio)
                .writeS3(destination("delivered/"), "doc-1/notice_redacted.txt",
                        "Dear {{NAME}}, your claim is approved.".getBytes(StandardCharsets.UTF_8));

        assertTrue(result.isOk(), result.getError());
        assertEquals("Dear {{NAME}}, your claim is approved.", read("delivered/doc-1/notice_redacted.txt"));
    }

    @Test
    void anExportFileIsStreamedFromDisk(@TempDir final Path dir) throws Exception {
        final Path export = Files.writeString(dir.resolve("export.jsonl"), "{\"id\":\"doc-1\"}\n");

        final DestinationWriter.Result result = writer(allowingMinio)
                .writeS3(destination("exports"), "batch-1.jsonl", export);

        assertTrue(result.isOk(), result.getError());
        assertEquals("{\"id\":\"doc-1\"}\n", read("exports/batch-1.jsonl"));
    }

    @Test
    void theTestButtonWritesATestObject() {
        final DestinationTester.TestResult result =
                new DestinationTester(new LocalDirectoryRoots(System.getProperty("java.io.tmpdir")), allowingMinio)
                        .testS3(endpoint, BUCKET, "probe/", USER, PASSWORD);

        assertTrue(result.isOk(), result.getError());
        final List<String> keys = keysUnder("probe/");
        assertEquals(1, keys.size(), keys.toString());
        assertTrue(keys.get(0).startsWith("probe/philter-workspace-test-"), keys.get(0));
    }

    @Test
    void wrongCredentialsAreReportedAndNothingIsWritten() {
        final DestinationTester.TestResult result =
                new DestinationTester(new LocalDirectoryRoots(System.getProperty("java.io.tmpdir")), allowingMinio)
                        .testS3(endpoint, BUCKET, "wrong-credentials/", USER, "not-the-password");

        assertFalse(result.isOk());
        assertTrue(result.getError().startsWith("Could not write to S3:"), result.getError());
        assertTrue(keysUnder("wrong-credentials/").isEmpty());
    }

    @Test
    void anEndpointTheAllowListRefusesIsNotWritten() {
        // A list that does not name MinIO's host refuses it, since the host is a private address.
        final DataSourceHostAllowList other = new DataSourceHostAllowList("s3.example.com");

        final DestinationWriter.Result result = writer(other)
                .writeS3(destination("refused/"), "doc.txt", "text".getBytes(StandardCharsets.UTF_8));

        assertFalse(result.isOk());
        assertEquals(DestinationWriter.ENDPOINT_NOT_ALLOWED, result.getError());
        assertTrue(keysUnder("refused/").isEmpty());
    }

    @Test
    void eachRequestIsCheckedEvenWhenTheUpFrontCheckWasPassed() {
        // The allow-list can change after a client is built; the request-time check still refuses it (#73).
        try (S3Client refusing = S3Clients.build(USER, PASSWORD, endpoint, new DataSourceHostAllowList("s3.example.com"))) {
            assertThrows(DataSourceHostAllowList.HostNotAllowedException.class, () -> refusing.putObject(
                    PutObjectRequest.builder().bucket(BUCKET).key("interceptor/doc.txt").build(),
                    RequestBody.fromString("text")));
        }
        assertTrue(keysUnder("interceptor/").isEmpty());
    }
}
