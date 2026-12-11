package com.seta.config;

import com.fasterxml.jackson.datatype.jsr310.ser.LocalDateSerializer;
import com.fasterxml.jackson.datatype.jsr310.ser.LocalDateTimeSerializer;
import com.fasterxml.jackson.datatype.jsr310.ser.LocalTimeSerializer;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.format.DateTimeFormatter;

/**
 * 统一 JSON 中的日期时间格式。
 *
 * <p>背景：Connector/J 8 默认把 MySQL 的 DATETIME 读成 {@link java.time.LocalDateTime}，
 * 而 {@code spring.jackson.date-format} 只作用于 {@link java.util.Date}，不会影响
 * java.time 类型，导致接口返回 {@code 2016-12-07T00:00:00} 这种带 T 的 ISO 串。</p>
 *
 * <p>前端页面（私信列表等）按 {@code yyyy-MM-dd HH:mm:ss} 展示日期；
 * 这里把 LocalDateTime / LocalDate / LocalTime 的序列化统一为该格式，
 * 避免页面上出现 “T” 和毫秒。</p>
 *
 * <p>只注册序列化器，不改反序列化：现有接口的日期入参仍按原字符串（yyyy-MM-dd HH:mm:ss）
 * 读取，不会影响既有表单与接口。</p>
 */
@Configuration
public class JacksonConfig {

    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");

    @Bean
    public Jackson2ObjectMapperBuilderCustomizer setaJavaTimeCustomizer() {
        return builder -> {
            builder.serializers(new LocalDateTimeSerializer(DATE_TIME));
            builder.serializers(new LocalDateSerializer(DATE));
            builder.serializers(new LocalTimeSerializer(TIME));
        };
    }
}