package com.triagedeck.alert.weather;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Timestamp;
import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 观测快照插入的参数绑定：PostgreSQL JDBC 无法从 {@link Instant} 推断 timestamptz 类型
 * （线上报错 “Can't infer the SQL type to use for an instance of java.time.Instant”），
 * 因此仓库必须绑定 {@link Timestamp}；这里锁住该行为，避免天气观测再次整批进 DLT。
 */
class WeatherObservationRepositoryTest {

    private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
    private final WeatherObservationRepository repository = new WeatherObservationRepository(jdbc);

    @Test
    void should_bind_observed_and_collected_at_as_timestamps() {
        Instant observedAt = Instant.parse("2026-12-07T12:30:00Z");
        Instant collectedAt = Instant.parse("2026-12-07T12:33:02.219395748Z");
        when(jdbc.update(anyString(), any(MapSqlParameterSource.class))).thenReturn(1);

        boolean inserted = repository.insertIfAbsent("obs:chengdu:2026-12-07T12:33:00Z", "OPEN_METEO",
                "chengdu", observedAt, collectedAt, new ObjectMapper().createObjectNode());

        assertThat(inserted).isTrue();
        ArgumentCaptor<MapSqlParameterSource> paramsCaptor =
                ArgumentCaptor.forClass(MapSqlParameterSource.class);
        verify(jdbc).update(anyString(), paramsCaptor.capture());
        MapSqlParameterSource params = paramsCaptor.getValue();
        assertThat(params.getValue("observedAt")).isEqualTo(Timestamp.from(observedAt));
        assertThat(params.getValue("collectedAt")).isEqualTo(Timestamp.from(collectedAt));
    }

    @Test
    void should_report_duplicate_when_insert_affects_no_row() {
        when(jdbc.update(anyString(), any(MapSqlParameterSource.class))).thenReturn(0);

        boolean inserted = repository.insertIfAbsent("obs:chengdu:duplicate", "OPEN_METEO", "chengdu",
                Instant.parse("2026-12-07T12:30:00Z"), Instant.parse("2026-12-07T12:33:00Z"), null);

        assertThat(inserted).isFalse();
    }
}
