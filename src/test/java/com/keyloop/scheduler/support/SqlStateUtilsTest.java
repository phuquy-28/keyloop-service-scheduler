package com.keyloop.scheduler.support;

import org.junit.jupiter.api.Test;

import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;

class SqlStateUtilsTest {

    @Test
    void extractsExclusionViolationFromCauseChain() {
        SQLException psql = new SQLException("conflicting key value violates exclusion constraint", "23P01");
        Throwable wrapper = new RuntimeException("data integrity", new RuntimeException(psql));

        assertThat(SqlStateUtils.extract(wrapper)).isEqualTo("23P01");
    }

    @Test
    void extractsUniqueViolationFromDirectSqlException() {
        SQLException psql = new SQLException("duplicate key value violates unique constraint", "23505");

        assertThat(SqlStateUtils.extract(psql)).isEqualTo("23505");
    }

    @Test
    void returnsNullWhenNoSqlStatePresent() {
        assertThat(SqlStateUtils.extract(new RuntimeException("no sql state"))).isNull();
        assertThat(SqlStateUtils.extract(new SQLException("no state"))).isNull();
    }
}
