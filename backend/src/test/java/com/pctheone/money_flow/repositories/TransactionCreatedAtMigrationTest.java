package com.pctheone.money_flow.repositories;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.UUID;

//---- V14 on a populated scratch schema: rows from before the migration must keep created_at NULL (the funnel then
//---- falls back to their date), only new inserts get now(). A single "ADD COLUMN ... DEFAULT now()" would stamp
//---- every existing row with the migration time instead.
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
public class TransactionCreatedAtMigrationTest {

    @Autowired
    DataSource dataSource;

    @Autowired
    JdbcTemplate jdbcTemplate;

    String schema = "v14_test_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);

    @AfterEach
    void dropSchema() {
        jdbcTemplate.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
    }

    @Test
    void existingTransactionsKeepNullAndNewOnesGetNow() {
        //---- Data goes in before V13: its display_number trigger resolves tables through search_path, not this schema.
        migrate("12");
        Integer owner = jdbcTemplate.queryForObject("INSERT INTO " + schema + ".owner (name, email, password_hash) " +
                "VALUES ('o', 'o@migration.test', ?) RETURNING owner_id", Integer.class, "x".repeat(60));
        Integer account = jdbcTemplate.queryForObject("INSERT INTO " + schema + ".account (owner_id, description, balance) " +
                "VALUES (?, 'Nubank', 10) RETURNING account_id", Integer.class, owner);
        Integer category = jdbcTemplate.queryForObject("INSERT INTO " + schema + ".category (description, owner_id, type) " +
                "VALUES ('mercado', ?, 'EXPENSE') RETURNING category_id", Integer.class, owner);
        Integer old = insertTransaction(owner, account, category);

        migrate("14");
        Integer fresh = insertTransactionAfterV13(owner, account, category);

        Assertions.assertNull(createdAt(old), "pre-V14 rows must stay NULL");
        Assertions.assertNotNull(createdAt(fresh), "new rows must get DEFAULT now()");
    }

    private Integer insertTransaction(Integer owner, Integer account, Integer category) {
        return jdbcTemplate.queryForObject("INSERT INTO " + schema + ".transactions " +
                "(owner_id, account_id, category_id, description, timestamp, amount, operation_type) " +
                "VALUES (?, ?, ?, 'carne', current_date - 3, 30, 'EXPENSE') RETURNING transactions_id",
                Integer.class, owner, account, category);
    }

    //---- One connection with this schema on the search_path, so the V13 trigger finds its tables.
    private Integer insertTransactionAfterV13(Integer owner, Integer account, Integer category) {
        return jdbcTemplate.execute((ConnectionCallback<Integer>) connection -> {
            try (Statement statement = connection.createStatement()) {
                statement.execute("SET search_path TO " + schema);
                ResultSet rs = statement.executeQuery("INSERT INTO transactions " +
                        "(owner_id, account_id, category_id, description, timestamp, amount, operation_type) VALUES (" +
                        owner + ", " + account + ", " + category + ", 'pao', current_date, 10, 'EXPENSE') RETURNING transactions_id");
                rs.next();
                int id = rs.getInt(1);
                statement.execute("RESET search_path");
                return id;
            }
        });
    }

    private LocalDateTime createdAt(Integer transactionId) {
        return jdbcTemplate.queryForObject("SELECT created_at FROM " + schema + ".transactions WHERE transactions_id = ?",
                LocalDateTime.class, transactionId);
    }

    private void migrate(String target) {
        Flyway.configure()
                .dataSource(dataSource)
                .schemas(schema)
                .createSchemas(true)
                .locations("classpath:db/migration")
                .target(target)
                .load()
                .migrate();
    }
}
