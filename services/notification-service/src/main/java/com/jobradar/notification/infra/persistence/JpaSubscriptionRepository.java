package com.jobradar.notification.infra.persistence;

import com.jobradar.notification.application.port.SubscriptionRepository;
import com.jobradar.notification.domain.ChannelSubscription;
import java.util.UUID;
import org.springframework.data.repository.Repository;

interface JpaSubscriptionRepository extends Repository<ChannelSubscription, UUID>, SubscriptionRepository {}
