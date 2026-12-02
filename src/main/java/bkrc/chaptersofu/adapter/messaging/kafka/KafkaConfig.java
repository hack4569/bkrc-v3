package bkrc.chaptersofu.adapter.messaging.kafka;

import bkrc.chaptersofu.application.coupon.required.IssuanceRequested;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.module.paramnames.ParameterNamesModule;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.ByteArrayDeserializer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.*;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.JacksonUtils;
import org.springframework.kafka.support.serializer.ErrorHandlingDeserializer;
import org.springframework.kafka.support.serializer.JsonDeserializer;
import org.springframework.kafka.support.serializer.JsonSerializer;
import org.springframework.util.backoff.FixedBackOff;

import java.util.Map;

@Configuration
@EnableKafka
public class KafkaConfig {

    private final String bootstrapServers;
    // spring-kafka 3.3(Spring Boot 3.5)에는 Jackson 3 용 JacksonMapperUtils 가 없으므로 Jackson 2 용 JacksonUtils 를 사용한다.
    // enhancedObjectMapper 는 JavaTimeModule/Jdk8Module 등록, 알 수 없는 필드 무시(FAIL_ON_UNKNOWN_PROPERTIES=false)를 적용한다.
    // ParameterNamesModule 을 추가 등록하는 이유: IssuanceRequested 는 기본 생성자 없이 final 필드 + 전체 인자 생성자만 있어서
    // Jackson 2 는 이 모듈(+ -parameters 컴파일 옵션, Spring Boot Gradle 플러그인이 기본 설정)이 없으면 역직렬화하지 못한다.
    // 주의: Spring Boot 4(spring-kafka 4.x)로 올리면 JsonSerializer/JsonDeserializer 가 deprecated 되므로
    //       JacksonJsonSerializer/JacksonJsonDeserializer + JacksonMapperUtils 로 다시 전환해야 한다.
    private final ObjectMapper objectMapper = JacksonUtils.enhancedObjectMapper()
            .registerModule(new ParameterNamesModule());

    public KafkaConfig(@Value("${spring.kafka.bootstrap-servers}") String bootstrapServers) {
        this.bootstrapServers = bootstrapServers;
    }

    @Bean
    public ProducerFactory<String, Object> producerFactory() {
        Map<String, Object> props = Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers,
                ProducerConfig.ACKS_CONFIG, "1"
        );
        return new DefaultKafkaProducerFactory<>(
                props,
                new StringSerializer(),
                new JsonSerializer<>(objectMapper)
        );
    }

    @Bean
    public KafkaTemplate<String, Object> kafkaTemplate(ProducerFactory<String, Object> producerFactory) {
        return new KafkaTemplate<>(producerFactory);
    }

    @Bean
    public ConsumerFactory<String, Object> consumerFactory() {
        Map<String, Object> props = Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers,
                ConsumerConfig.GROUP_ID_CONFIG, IssuanceTopics.CONSUMER_GROUP,
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest"
        );
        JsonDeserializer<IssuanceRequested> jsonDelegate =
                new JsonDeserializer<>(IssuanceRequested.class, objectMapper);
        // JsonSerializer 가 기본으로 넣는 타입 헤더(__TypeId__)의 패키지를 신뢰해야 역직렬화가 허용된다.
        // 기존 값(com.apiece...)은 다른 프로젝트 패키지라 이 프로젝트의 IssuanceRequested 가 거부되므로 실제 패키지로 바꾼다.
        // 주의: IssuanceRequested 패키지를 옮기면 이 값도 함께 바꿔야 한다.
        jsonDelegate.addTrustedPackages(IssuanceRequested.class.getPackageName());
        // __TypeId__ 헤더를 무시하고 항상 IssuanceRequested 로 역직렬화한다.
        // 이유: IssuanceRequested 를 adapter 에서 application 패키지로 옮겼기 때문에, 이전 배포에서 발행돼
        //       헤더에 옛 FQCN 이 남은 메시지도 실패 없이 소비하기 위함이다. 이 토픽은 단일 타입만 다루므로 헤더가 필요 없다.
        jsonDelegate.setUseTypeHeaders(false);
        @SuppressWarnings("unchecked")
        ErrorHandlingDeserializer<Object> valueDeserializer =
                (ErrorHandlingDeserializer<Object>) (ErrorHandlingDeserializer<?>)
                        new ErrorHandlingDeserializer<>(jsonDelegate);
        return new DefaultKafkaConsumerFactory<>(props, new StringDeserializer(), valueDeserializer);
    }

    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, Object> kafkaListenerContainerFactory(
            ConsumerFactory<String, Object> consumerFactory,
            DefaultErrorHandler errorHandler
    ) {
        ConcurrentKafkaListenerContainerFactory<String, Object> factory =
                new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(consumerFactory);
        factory.setCommonErrorHandler(errorHandler);
        return factory;
    }

    @Bean
    public ConsumerFactory<String, byte[]> dltConsumerFactory() {
        Map<String, Object> props = Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers,
                ConsumerConfig.GROUP_ID_CONFIG, "issuance-dlt-log",
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest"
        );
        return new DefaultKafkaConsumerFactory<>(props, new StringDeserializer(), new ByteArrayDeserializer());
    }

    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, byte[]> dltKafkaListenerContainerFactory(
            ConsumerFactory<String, byte[]> dltConsumerFactory
    ) {
        ConcurrentKafkaListenerContainerFactory<String, byte[]> factory =
                new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(dltConsumerFactory);
        factory.setCommonErrorHandler(
                new DefaultErrorHandler(new FixedBackOff(5_000L, FixedBackOff.UNLIMITED_ATTEMPTS))
        );
        return factory;
    }
}
