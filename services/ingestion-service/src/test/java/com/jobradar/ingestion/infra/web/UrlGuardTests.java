package com.jobradar.ingestion.infra.web;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.net.URI;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Literal addresses only, so no test needs DNS. */
class UrlGuardTests {

    @ParameterizedTest
    @ValueSource(strings = {
        "http://127.0.0.1/", "http://10.0.0.5/", "http://192.168.1.1/", "http://172.16.0.1/",
        "http://169.254.169.254/latest", "http://0.0.0.0/", "http://[::1]/", "http://[fd00::1]/",
        "http://100.64.0.1/", "http://100.127.255.254/", "http://0.1.2.3/", "http://[::ffff:127.0.0.1]/",
        "https://93.184.216.34:8443/", "ftp://93.184.216.34/", "file:///etc/passwd"
    })
    void refusesPrivateAddressesOddPortsAndOtherSchemes(String url) {
        assertThatIllegalArgumentException().isThrownBy(() -> UrlGuard.PUBLIC_ONLY.check(URI.create(url)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://93.184.216.34/jobs/1", "http://93.184.216.34:80/", "https://[2606:4700::1111]/",
        "http://100.63.255.255/", "http://100.128.0.1/"})
    void allowsPublicAddresses(String url) {
        assertThatCode(() -> UrlGuard.PUBLIC_ONLY.check(URI.create(url))).doesNotThrowAnyException();
    }
}
