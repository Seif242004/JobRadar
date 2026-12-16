package com.jobradar.tailoring.infra.storage;

import com.jobradar.tailoring.application.port.CvStorage;
import java.io.InputStream;
import java.util.List;
import java.util.Optional;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.Delete;
import software.amazon.awssdk.services.s3.model.DeleteObjectsRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.ObjectIdentifier;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Object;

/**
 * PDFs in S3 or MinIO. Objects are private (no ACL), so a PDF is only reachable through this service's
 * owner-checked endpoint, never by a guessable URL.
 */
public class S3CvStorage implements CvStorage, AutoCloseable {

    /** DeleteObjects takes at most 1000 keys per call. */
    static final int DELETE_BATCH = 1000;

    private final S3Client s3;
    private final String bucket;

    public S3CvStorage(S3Client s3, String bucket) {
        this.s3 = s3;
        this.bucket = bucket;
    }

    @Override
    public void put(String key, byte[] pdf) {
        try {
            s3.putObject(PutObjectRequest.builder().bucket(bucket).key(key).contentType("application/pdf").build(),
                    RequestBody.fromBytes(pdf));
        } catch (SdkException e) {
            throw new StorageException("could not write " + key, e);
        }
    }

    @Override
    public Optional<InputStream> open(String key) {
        try {
            return Optional.of(s3.getObject(GetObjectRequest.builder().bucket(bucket).key(key).build()));
        } catch (NoSuchKeyException e) {
            return Optional.empty();
        } catch (SdkException e) {
            throw new StorageException("could not read " + key, e);
        }
    }

    @Override
    public int deletePrefix(String prefix) {
        try {
            List<ObjectIdentifier> keys = s3.listObjectsV2Paginator(
                            ListObjectsV2Request.builder().bucket(bucket).prefix(prefix).build())
                    .contents().stream()
                    .map(S3Object::key)
                    .map(k -> ObjectIdentifier.builder().key(k).build())
                    .toList();
            for (int from = 0; from < keys.size(); from += DELETE_BATCH) {
                List<ObjectIdentifier> batch = keys.subList(from, Math.min(keys.size(), from + DELETE_BATCH));
                s3.deleteObjects(DeleteObjectsRequest.builder().bucket(bucket)
                        .delete(Delete.builder().objects(batch).quiet(true).build()).build());
            }
            return keys.size();
        } catch (SdkException e) {
            throw new StorageException("could not delete " + prefix, e);
        }
    }

    /** Spring calls this on shutdown (inferred destroy method), releasing the HTTP connection pool. */
    @Override
    public void close() {
        s3.close();
    }
}
