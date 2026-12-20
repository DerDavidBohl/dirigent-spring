package org.davidbohl.dirigent.database.upgrade;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;

final class DatabaseUpgradeSupport {

    private DatabaseUpgradeSupport() {
    }

    static void ensureValueStatusColumn(Connection connection) throws Exception {
        boolean exists = false;
        try (Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery("PRAGMA table_info(secret)")) {
            while (rows.next()) {
                if ("value_status".equals(rows.getString("name"))) {
                    exists = true;
                }
            }
        }
        if (!exists) {
            try (Statement statement = connection.createStatement()) {
                statement.execute("ALTER TABLE secret ADD COLUMN value_status TEXT");
            }
        }
    }

    static boolean tableExists(Connection connection, String table) throws Exception {
        try (var select = connection.prepareStatement(
                "SELECT 1 FROM sqlite_master WHERE type='table' AND name=?")) {
            select.setString(1, table);
            try (ResultSet rows = select.executeQuery()) {
                return rows.next();
            }
        }
    }
}
