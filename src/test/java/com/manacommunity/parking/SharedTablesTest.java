package com.manacommunity.parking;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

/** Starts with the production schema settings against an empty database. */
@ActiveProfiles("test")
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:sharedtables;DB_CLOSE_DELAY=-1;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;INIT=CREATE SCHEMA IF NOT EXISTS manacommunity",
        "spring.jpa.hibernate.ddl-auto=update",
        "spring.jpa.properties.hibernate.hbm2ddl.schema_filter_provider=com.manacommunity.parking.config.ParkingTablesOnly"})
class SharedTablesTest {

    @Autowired JdbcTemplate jdbc;

    @Test
    void onlyParkingTablesAreCreated() {
        assertThat(jdbc.queryForList("select table_name from information_schema.tables where table_schema = 'manacommunity'",
                String.class)).hasSize(9).allMatch(name -> name.startsWith("parking_"));
    }
}
