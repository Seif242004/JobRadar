package com.jobradar.starter.events;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.beans.factory.support.BeanDefinitionRegistryPostProcessor;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.task.TaskExecutionAutoConfiguration;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.context.annotation.Bean;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.core.MethodIntrospector;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.env.Environment;
import org.springframework.expression.spel.support.StandardEvaluationContext;
import org.springframework.context.expression.BeanFactoryResolver;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.modulith.events.EventExternalizationConfiguration;
import org.springframework.modulith.events.support.BrokerRouting;
import org.springframework.modulith.events.support.EventExternalizerModuleListener;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@code jobradar.events.transport=local}: events travel through {@link LocalEventBus} instead of Kafka.
 * Used by the one-process deploy, where every service shares a JVM and no broker is running.
 *
 * <ul>
 *   <li>The outbox (Spring Modulith) hands each publication to the bus instead of a Kafka producer.
 *       {@link LocalTransportEnvironmentPostProcessor} switches Modulith's Kafka externalizer off.</li>
 *   <li>{@code @KafkaListener} methods are not turned into Kafka consumers; they subscribe to the bus.</li>
 * </ul>
 */
// Before Boot's task executor, which otherwise adds a second AsyncConfigurer; Spring accepts only one.
@AutoConfiguration(after = OutboxAutoConfiguration.class, before = TaskExecutionAutoConfiguration.class)
@ConditionalOnClass({EventExternalizationConfiguration.class, KafkaListener.class})
@ConditionalOnProperty(name = LocalTransportAutoConfiguration.TRANSPORT, havingValue = "local")
public class LocalTransportAutoConfiguration {

    public static final String TRANSPORT = "jobradar.events.transport";
    /** False when a launcher opens the bus itself once every service has started. */
    public static final String AUTO_OPEN = "jobradar.events.local.auto-open";

    private static final String KAFKA_LISTENER_PROCESSOR =
            "org.springframework.kafka.config.internalKafkaListenerAnnotationProcessor";

    /** No Kafka consumers: the listener annotation processor is removed before it can create any. */
    @Bean
    static BeanDefinitionRegistryPostProcessor jobRadarNoKafkaConsumers() {
        return new BeanDefinitionRegistryPostProcessor() {
            @Override
            public void postProcessBeanDefinitionRegistry(BeanDefinitionRegistry registry) {
                if (registry.containsBeanDefinition(KAFKA_LISTENER_PROCESSOR)) {
                    registry.removeBeanDefinition(KAFKA_LISTENER_PROCESSOR);
                }
            }

            @Override
            public void postProcessBeanFactory(ConfigurableListableBeanFactory beanFactory) {
            }
        };
    }

    /** Subscribes every {@code @KafkaListener} method of this service to the bus. */
    @Bean
    static BeanPostProcessor jobRadarLocalListeners(Environment environment) {
        String owner = environment.getProperty("jobradar.service", "jobradar-service");
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName) throws BeansException {
                Class<?> type = AopUtils.getTargetClass(bean);
                Map<Method, KafkaListener> methods = MethodIntrospector.selectMethods(type,
                        (MethodIntrospector.MetadataLookup<KafkaListener>) m ->
                                AnnotatedElementUtils.findMergedAnnotation(m, KafkaListener.class));
                methods.forEach((method, listener) -> {
                    if (method.getParameterCount() != 1) {
                        throw new IllegalStateException("Local transport needs one parameter on " + method);
                    }
                    List<String> topics = Arrays.stream(listener.topics())
                            .map(environment::resolveRequiredPlaceholders)
                            .toList();
                    Method invocable = AopUtils.selectInvocableMethod(method, bean.getClass());
                    LocalEventBus.get().subscribe(owner, topics, bean, invocable);
                });
                return bean;
            }
        };
    }

    @Bean
    ApplicationListener<ContextClosedEvent> jobRadarLocalUnsubscribe(Environment environment) {
        String owner = environment.getProperty("jobradar.service", "jobradar-service");
        return event -> LocalEventBus.get().unsubscribe(owner);
    }

    @Bean
    @ConditionalOnProperty(name = AUTO_OPEN, havingValue = "true", matchIfMissing = true)
    ApplicationListener<ApplicationReadyEvent> jobRadarLocalOpen() {
        return event -> LocalEventBus.get().open();
    }

    @Bean
    LocalPublisherThreads jobRadarLocalPublisherThreads() {
        return new LocalPublisherThreads(LocalEventBus.get());
    }

    /** The outbox's transport: the envelope as JSON, to the topic and key the routing names. */
    @Bean
    EventExternalizerModuleListener jobRadarLocalEventExternalizer(EventExternalizationConfiguration configuration,
            JsonMapper jsonMapper, BeanFactory beanFactory) {
        StandardEvaluationContext evaluation = new StandardEvaluationContext();
        evaluation.setBeanResolver(new BeanFactoryResolver(beanFactory));
        return new EventExternalizerModuleListener(configuration, (payload, target) -> {
            BrokerRouting routing = BrokerRouting.of(target, evaluation);
            String json;
            try {
                json = payload instanceof String text ? text : jsonMapper.writeValueAsString(payload);
            } catch (RuntimeException e) {
                return CompletableFuture.failedFuture(e);
            }
            return LocalEventBus.get().publish(routing.getTarget(payload), routing.getKey(payload), json);
        }, beanFactory);
    }
}
