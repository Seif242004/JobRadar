package com.jobradar.identity.config;

import com.jobradar.identity.application.SigningKeys;
import com.jobradar.starter.JobRadarProperties;
import java.time.Clock;
import org.springframework.security.oauth2.jwt.JwtDecoder;

/** Lets tests in other packages build the decoder exactly as the bean method does. */
public final class LocalJwtDecoderConfigAccess {

    private LocalJwtDecoderConfigAccess() {}

    public static JwtDecoder decoder(SigningKeys signingKeys, JobRadarProperties properties, Clock clock) {
        return new LocalJwtDecoderConfig().jwtDecoder(signingKeys, properties, clock);
    }
}
