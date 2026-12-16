package com.jobradar.tailoring.config;

import com.jobradar.tailoring.application.port.CvStorage;
import com.jobradar.tailoring.infra.storage.LocalCvStorage;
import com.jobradar.tailoring.infra.storage.S3CvStorage;
import java.net.URI;
import java.nio.file.Path;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3ClientBuilder;

/** S3 or MinIO when {@code S3_BUCKET} is set; the local filesystem otherwise. */
@Configuration(proxyBeanMethods = false)
public class StorageConfig {

    private static final Logger log = LoggerFactory.getLogger(StorageConfig.class);

    @Bean
    CvStorage cvStorage(TailoringProperties properties) {
        TailoringProperties.Storage storage = properties.storage();
        if (!storage.s3()) {
            Path dir = Path.of(storage.localDir());
            log.info("S3_BUCKET not set; CV PDFs are stored under {}", dir.toAbsolutePath());
            return new LocalCvStorage(dir);
        }
        log.info("CV PDFs are stored in bucket {}", storage.bucket());
        return new S3CvStorage(s3Client(storage), storage.bucket());
    }

    static S3Client s3Client(TailoringProperties.Storage storage) {
        S3ClientBuilder builder = S3Client.builder()
                .region(Region.of(storage.region()))
                .forcePathStyle(storage.pathStyle())
                .credentialsProvider(storage.staticCredentials()
                        ? StaticCredentialsProvider.create(AwsBasicCredentials.create(storage.accessKey(), storage.secretKey()))
                        : DefaultCredentialsProvider.builder().build());
        if (storage.endpoint() != null && !storage.endpoint().isBlank()) {
            builder.endpointOverride(URI.create(storage.endpoint()));
        }
        return builder.build();
    }
}
