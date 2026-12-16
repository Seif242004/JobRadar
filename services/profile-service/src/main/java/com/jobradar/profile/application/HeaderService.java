package com.jobradar.profile.application;

import com.jobradar.contracts.events.ProfileSection;
import com.jobradar.profile.application.port.CvHeaderRepository;
import com.jobradar.profile.application.view.HeaderView;
import com.jobradar.profile.domain.CvHeader;
import com.jobradar.profile.domain.HeaderValues;
import java.time.Clock;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class HeaderService {

    private final CvHeaderRepository headers;
    private final ProfileProvisioningService provisioning;
    private final ProfileChanges changes;
    private final Clock clock;

    public HeaderService(CvHeaderRepository headers, ProfileProvisioningService provisioning, ProfileChanges changes,
            Clock clock) {
        this.headers = headers;
        this.provisioning = provisioning;
        this.changes = changes;
        this.clock = clock;
    }

    @Transactional
    public HeaderView replace(UUID userId, HeaderValues values) {
        CvHeader header = load(userId);
        if (!values.equals(header.values())) {
            header.replace(values, clock.instant());
            changes.record(userId, ProfileSection.HEADER);
        }
        return HeaderView.of(header.values());
    }

    /** Fills empty header fields from an import; returns whether anything changed. Caller announces it. */
    @Transactional
    public boolean fillMissing(UUID userId, HeaderValues found) {
        return load(userId).fillMissing(found, clock.instant());
    }

    CvHeader load(UUID userId) {
        provisioning.ensureProfile(userId);
        return headers.findById(userId).orElseThrow(() -> new IllegalStateException("header missing for " + userId));
    }
}
