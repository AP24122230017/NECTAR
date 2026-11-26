
package com.nectar.persistence;

import com.nectar.config.DatabaseConfig;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;

public class DatabaseConnectionCheck {

    public static void main(String[] args) {

        DatabaseConfig config = new DatabaseConfig();

        try (DatabaseManager databaseManager =
                     new DatabaseManager(config)) {

            try (Connection connection =
                         databaseManager.getConnection();
                 Statement statement = connection.createStatement();
                 ResultSet resultSet = statement.executeQuery(
                         "SELECT DATABASE(), CURRENT_USER(), VERSION()"
                 )) {

                if (resultSet.next()) {
                    System.out.println(
                            "NECTAR DATABASE CONNECTION SUCCESSFUL"
                    );

                    System.out.println(
                            "Database: " + resultSet.getString(1)
                    );

                    System.out.println(
                            "User: " + resultSet.getString(2)
                    );

                    System.out.println(
                            "MySQL Version: " + resultSet.getString(3)
                    );
                }
            }

        } catch (Exception exception) {

            System.err.println("DATABASE CONNECTION FAILED");
            System.err.println(exception.getMessage());

            System.exit(1);
        }
    }
}
