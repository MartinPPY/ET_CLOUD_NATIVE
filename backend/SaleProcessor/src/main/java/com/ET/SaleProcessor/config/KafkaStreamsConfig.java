package com.ET.SaleProcessor.config;

import com.ET.SaleProcessor.streams.SaleBusinessTopology;
import java.util.HashMap;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.common.serialization.Serdes;
import org.apache.kafka.streams.StreamsBuilder;
import org.apache.kafka.streams.StreamsConfig;
import org.apache.kafka.streams.kstream.KStream;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.EnableKafkaStreams;
import org.springframework.kafka.annotation.KafkaStreamsDefaultConfiguration;
import org.springframework.kafka.config.KafkaStreamsConfiguration;
import org.springframework.kafka.config.StreamsBuilderFactoryBeanConfigurer;

@Slf4j
@Configuration(proxyBeanMethods = false)
@EnableKafkaStreams
@ConditionalOnProperty(name = "app.kafka.enabled", havingValue = "true", matchIfMissing = true)
public class KafkaStreamsConfig {

    @Bean(name = KafkaStreamsDefaultConfiguration.DEFAULT_STREAMS_CONFIG_BEAN_NAME)
    KafkaStreamsConfiguration defaultKafkaStreamsConfig(
            @Value("${spring.kafka.bootstrap-servers:localhost:9092}") String bootstrapServers,
            AppProcessorProperties properties
    ) {
        Map<String, Object> props = new HashMap<>();
        props.put(StreamsConfig.APPLICATION_ID_CONFIG, properties.getApplicationId());
        props.put(StreamsConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        props.put(StreamsConfig.DEFAULT_KEY_SERDE_CLASS_CONFIG, Serdes.StringSerde.class.getName());
        props.put(StreamsConfig.DEFAULT_VALUE_SERDE_CLASS_CONFIG, Serdes.StringSerde.class.getName());
        props.put(StreamsConfig.STATE_DIR_CONFIG, properties.getStateDir());
        props.put(StreamsConfig.COMMIT_INTERVAL_MS_CONFIG, properties.getCommitIntervalMs());
        props.put(StreamsConfig.STATESTORE_CACHE_MAX_BYTES_CONFIG, properties.getCacheMaxBytes());
        // exactly_once_v2: dedup store + outputs + offsets are committed atomically (needs
        // transaction.state.log.min.isr <= live brokers; set to 1 for the 2-broker cluster).
        props.put(StreamsConfig.PROCESSING_GUARANTEE_CONFIG, properties.getProcessingGuarantee());
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        return new KafkaStreamsConfiguration(props);
    }

    @Bean
    StreamsBuilderFactoryBeanConfigurer streamsStateListenerConfigurer() {
        return factoryBean -> factoryBean.setStateListener((newState, oldState) ->
                log.info("Kafka Streams state changed: {} -> {}", oldState, newState));
    }

    @Bean
    KStream<String, String> saleBusinessStream(StreamsBuilder streamsBuilder, SaleBusinessTopology topology) {
        return topology.buildTopology(streamsBuilder);
    }
}
