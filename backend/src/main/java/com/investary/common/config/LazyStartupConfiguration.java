package com.investary.common.config;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.boot.LazyInitializationExcludeFilter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationInitializer;
import org.springframework.context.ApplicationListener;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.MethodIntrospector;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.util.ClassUtils;

/**
 * Faster local startup (ADR 0021), active only with {@code spring.main.lazy-initialization=true}, which the dev profile
 * sets ({@code INVESTARY_LAZY_INIT}); tests and the packaged jar start eagerly as before.
 * <ul>
 *   <li>Flyway migrations stay eager, so the API never serves before the schema is migrated.</li>
 *   <li>Once the application is ready, a background thread creates the remaining singletons: first the beans with
 *       {@code @Scheduled} methods (the job workers, which start a few seconds after "Started"), then all others, so
 *       the first requests are not slow and a wiring error is still logged within seconds of startup.</li>
 * </ul>
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnBooleanProperty("spring.main.lazy-initialization")
public class LazyStartupConfiguration {

    @Bean
    static LazyInitializationExcludeFilter eagerMigrations() {
        return (name, definition, type) -> FlywayMigrationInitializer.class.isAssignableFrom(type);
    }

    @Bean
    static BackgroundWarmup backgroundWarmup(ConfigurableListableBeanFactory beanFactory) {
        return new BackgroundWarmup(beanFactory);
    }

    /** Creates the lazy singletons after startup, scheduled beans first. */
    public static final class BackgroundWarmup implements ApplicationListener<ApplicationReadyEvent> {

        private static final Logger log = LoggerFactory.getLogger(BackgroundWarmup.class);

        private final ConfigurableListableBeanFactory beanFactory;

        BackgroundWarmup(ConfigurableListableBeanFactory beanFactory) {
            this.beanFactory = beanFactory;
        }

        @Override
        public void onApplicationEvent(ApplicationReadyEvent event) {
            Thread.ofPlatform().daemon().name("startup-warmup").start(this::warmUp);
        }

        /** Creates every singleton, scheduled beans first; returns the number of failures. */
        int warmUp() {
            long started = System.nanoTime();
            List<String> scheduled = new ArrayList<>();
            List<String> others = new ArrayList<>();
            for (String name : beanFactory.getBeanDefinitionNames()) {
                BeanDefinition definition = beanFactory.getMergedBeanDefinition(name);
                if (definition.isAbstract() || !definition.isSingleton()) {
                    continue;
                }
                (hasScheduledMethods(beanFactory.getType(name, false)) ? scheduled : others).add(name);
            }
            int failed = 0;
            for (String name : concat(scheduled, others)) {
                try {
                    beanFactory.getBean(name);
                } catch (RuntimeException e) {
                    failed++;
                    log.error("Startup warm-up could not create bean '{}'", name, e);
                }
            }
            log.info("Startup warm-up created {} beans ({} scheduled) in {} ms, {} failed",
                    scheduled.size() + others.size(), scheduled.size(), (System.nanoTime() - started) / 1_000_000, failed);
            return failed;
        }

        static boolean hasScheduledMethods(Class<?> type) {
            if (type == null) {
                return false;
            }
            Map<Method, Boolean> methods = MethodIntrospector.selectMethods(ClassUtils.getUserClass(type),
                    (MethodIntrospector.MetadataLookup<Boolean>) method ->
                            AnnotatedElementUtils.hasAnnotation(method, Scheduled.class) ? Boolean.TRUE : null);
            return !methods.isEmpty();
        }

        private static List<String> concat(List<String> first, List<String> second) {
            List<String> all = new ArrayList<>(first);
            all.addAll(second);
            return all;
        }
    }
}
