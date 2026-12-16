package com.jobradar.profile.infra.persistence;

import com.jobradar.profile.application.port.BaseCvRepository;
import com.jobradar.profile.domain.BaseCv;
import java.util.UUID;
import org.springframework.data.repository.Repository;

interface JpaBaseCvRepository extends Repository<BaseCv, UUID>, BaseCvRepository {}
