package com.jobradar.tailoring.infra.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.jobradar.tailoring.application.port.CvStorage;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectsRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Object;
import software.amazon.awssdk.services.s3.paginators.ListObjectsV2Iterable;

class S3CvStorageTest {

    private final S3Client s3 = mock(S3Client.class);
    private final S3CvStorage storage = new S3CvStorage(s3, "cvs");

    @Test
    void putsPdfsIntoTheBucketWithTheirContentType() {
        storage.put("cv/u1/a.pdf", new byte[] {1});

        ArgumentCaptor<PutObjectRequest> request = ArgumentCaptor.forClass(PutObjectRequest.class);
        verify(s3).putObject(request.capture(), any(RequestBody.class));
        assertThat(request.getValue().bucket()).isEqualTo("cvs");
        assertThat(request.getValue().key()).isEqualTo("cv/u1/a.pdf");
        assertThat(request.getValue().contentType()).isEqualTo("application/pdf");
    }

    @Test
    void aMissingObjectIsEmptyAndOtherFailuresAreStorageErrors() {
        when(s3.getObject(any(GetObjectRequest.class))).thenThrow(NoSuchKeyException.builder().build());
        assertThat(storage.open("cv/u1/a.pdf")).isEmpty();

        when(s3.putObject(any(PutObjectRequest.class), any(RequestBody.class)))
                .thenThrow(SdkClientException.create("connection refused"));
        assertThatThrownBy(() -> storage.put("k", new byte[0])).isInstanceOf(CvStorage.StorageException.class);
    }

    @Test
    void deletesEveryObjectUnderThePrefixInBatchesOfAThousand() {
        List<S3Object> objects = IntStream.range(0, 1500).mapToObj(i -> S3Object.builder().key("cv/u1/" + i).build())
                .toList();
        when(s3.listObjectsV2Paginator(any(ListObjectsV2Request.class)))
                .thenAnswer(inv -> new ListObjectsV2Iterable(s3, inv.getArgument(0)));
        when(s3.listObjectsV2(any(ListObjectsV2Request.class)))
                .thenReturn(ListObjectsV2Response.builder().contents(objects).isTruncated(false).build());

        assertThat(storage.deletePrefix("cv/u1/")).isEqualTo(1500);

        ArgumentCaptor<DeleteObjectsRequest> deletes = ArgumentCaptor.forClass(DeleteObjectsRequest.class);
        verify(s3, times(2)).deleteObjects(deletes.capture());
        assertThat(deletes.getAllValues()).extracting(d -> d.delete().objects().size()).containsExactly(1000, 500);
        assertThat(deletes.getAllValues()).allSatisfy(d -> assertThat(d.bucket()).isEqualTo("cvs"));
    }

    @Test
    void nothingToDeleteSendsNoDeleteRequest() {
        when(s3.listObjectsV2Paginator(any(ListObjectsV2Request.class)))
                .thenAnswer(inv -> new ListObjectsV2Iterable(s3, inv.getArgument(0)));
        when(s3.listObjectsV2(any(ListObjectsV2Request.class)))
                .thenReturn(ListObjectsV2Response.builder().isTruncated(false).build());

        assertThat(storage.deletePrefix("cv/u1/")).isZero();
        verify(s3, never()).deleteObjects(any(DeleteObjectsRequest.class));
    }
}
