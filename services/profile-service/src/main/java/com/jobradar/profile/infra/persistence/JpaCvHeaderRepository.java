package com.jobradar.profile.infra.persistence;

import com.jobradar.profile.application.port.CvHeaderRepository;
import com.jobradar.profile.domain.CvHeader;
import java.util.UUID;
import org.springframework.data.repository.Repository;

interface JpaCvHeaderRepository extends Repository<CvHeader, UUID>, CvHeaderRepository {}
