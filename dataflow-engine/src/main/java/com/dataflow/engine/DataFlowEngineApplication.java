package com.dataflow.engine;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * ============================================================
 * DataFlowEngineApplication — The Application Entry Point
 * ============================================================
 *
 * This is the class with the main() method — the first thing
 * the JVM executes when you run the JAR.
 *
 * @SpringBootApplication is a composite annotation that combines:
 *
 *                        1. @Configuration — This class can declare @Bean
 *                        methods
 *                        2. @EnableAutoConfiguration — Spring Boot
 *                        auto-configures beans
 *                        based on JARs on the classpath
 *                        (e.g., sees MySQL driver → configures DataSource)
 *                        3. @ComponentScan — Scans this package and
 *                        sub-packages for
 *                        @Component, @Service, @Repository, @Controller
 *
 * @EnableAsync — Activates Spring's async task execution.
 *              Without this, @Async annotations on methods do NOTHING.
 *              With this, Spring wraps those methods in a proxy that
 *              executes them on a separate thread pool.
 *
 * @EnableScheduling — Activates cron-like scheduled tasks.
 *                   Needed for our cleanup/reporting jobs that run on a timer.
 *
 *                   ============================================================
 *                   HOW SPRING BOOT STARTS:
 *                   ============================================================
 *                   1. JVM calls main()
 *                   2. SpringApplication.run() bootstraps the
 *                   ApplicationContext
 *                   3. Auto-configuration fires (DataSource, JPA, Tomcat, etc.)
 *                   4. @Component classes are instantiated and wired together
 *                   5. Embedded Tomcat starts on port 8080
 *                   6. Application is ready to accept requests
 *                   ============================================================
 */
@SpringBootApplication
@EnableAsync
@EnableScheduling
public class DataFlowEngineApplication {

    public static void main(String[] args) {
        SpringApplication.run(DataFlowEngineApplication.class, args);
        System.out.println("""
                ╔══════════════════════════════════════════════════╗
                ║     DataFlow Ingestion Engine - STARTED          ║
                ║     API Base: http://localhost:8080/api/v1       ║
                ║    Health: http://localhost:8080/actuator/health ║
                ║     Use the project : http://localhost:8080/     ║
                ╚══════════════════════════════════════════════════╝
                                """);
    }

    /**
     * Provide a Jackson 2 ObjectMapper bean.
     *
     * WHY: Spring Boot 4 auto-configures a Jackson 3 (tools.jackson) JsonMapper
     * but does NOT provide a com.fasterxml.jackson.databind.ObjectMapper bean.
     * JsonParserStrategy injects the Jackson 2 ObjectMapper (because jackson-
     * dataformat-csv pulls Jackson 2 onto the classpath and the class was
     * written against that API). Without this bean the context fails to start.
     *
     * @Primary: marks this as the preferred ObjectMapper if there are ever
     * multiple candidates, ensuring consistent behaviour across the app.
     *
     * The write-dates-as-timestamps=false property in application.properties
     * controls ISO-8601 serialization of LocalDateTime fields globally via
     * Spring Boot's Jackson auto-configuration layer.
     */
    @Bean
    @Primary
    public ObjectMapper objectMapper() {
        return new ObjectMapper();
    }

}
