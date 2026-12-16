package com.jobradar.identity.infra.persistence;

import com.jobradar.identity.application.port.UserRepository;
import com.jobradar.identity.domain.AppUser;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * Spring Data implements the port: CRUD-shaped methods go to the standard JPA repository, the rest are
 * derived or written out below. Extending the bare {@link Repository} keeps the exposed surface to what
 * the port declares.
 */
interface JpaUserRepository extends Repository<AppUser, UUID>, UserRepository {

    @Override
    @Query("select u from AppUser u where u.deletedAt >= :since order by u.deletedAt")
    List<AppUser> findDeletedSince(@Param("since") Instant since);
}
