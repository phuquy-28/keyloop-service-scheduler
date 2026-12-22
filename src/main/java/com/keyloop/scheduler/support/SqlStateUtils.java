package com.keyloop.scheduler.support;

import java.sql.SQLException;

public final class SqlStateUtils {

    public static final String EXCLUSION_VIOLATION = "23P01";
    public static final String UNIQUE_VIOLATION = "23505";

    private SqlStateUtils() {
    }

    /**
     * Walks the cause chain and returns the first PostgreSQL SQLState found, or null.
     */
    public static String extract(Throwable throwable) {
        Throwable current = throwable;
        while (current != null) {
            if (current instanceof SQLException sqlException) {
                String sqlState = sqlException.getSQLState();
                if (sqlState != null && !sqlState.isBlank()) {
                    return sqlState;
                }
            }
            current = current.getCause();
        }
        return null;
    }
}
