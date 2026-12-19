package com.urbanmove.profiles.model;

import java.sql.Connection;

/** Solo para UsersArchitectureTest: un dominio que usa JDBC debe hacer fallar la regla del dominio. */
public class ForbiddenJdbcDependency {
    private Connection connection;

    public Connection connection() {
        return connection;
    }
}
