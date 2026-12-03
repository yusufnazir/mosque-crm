package com.mosque.crm.liquibase;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.mosque.crm.util.PersonPhoneNumbers;

import liquibase.change.custom.CustomTaskChange;
import liquibase.database.Database;
import liquibase.database.jvm.JdbcConnection;
import liquibase.exception.CustomChangeException;
import liquibase.exception.DatabaseException;
import liquibase.exception.ValidationErrors;
import liquibase.resource.ResourceAccessor;

/**
 * One-time cleanup of the persons phone columns.
 *
 * <p>Splits values that hold two numbers ({@code "8408194 / 442091"}) into
 * {@code phone} and the new {@code phone_secondary}, and normalizes both to E.164
 * (Suriname numbers get {@code +597}). Numbers that cannot be normalized without
 * guessing are stored exactly as typed instead of being dropped.</p>
 */
public class DataSplitSecondaryPersonPhones implements CustomTaskChange {

    private static final Logger log = LoggerFactory.getLogger(DataSplitSecondaryPersonPhones.class);
    private static final int PAGE_SIZE = 500;

    @Override
    public void execute(Database database) throws CustomChangeException {
        if (!(database.getConnection() instanceof JdbcConnection connection)) {
            throw new CustomChangeException("Person phone split requires a JDBC connection");
        }
        String selectSql = "SELECT id, phone, phone_secondary FROM persons"
                + " WHERE id > ? ORDER BY id LIMIT " + PAGE_SIZE;
        String updateSql = "UPDATE persons SET phone = ?, phone_secondary = ? WHERE id = ?";
        long lastId = Long.MIN_VALUE;
        int updated = 0;
        int unchanged = 0;
        int skipped = 0;
        int problems = 0;

        // Liquibase owns the transaction; never commit here or swallow a failed update.
        try (PreparedStatement select = connection.prepareStatement(selectSql);
                PreparedStatement update = connection.prepareStatement(updateSql)) {
            while (true) {
                select.setLong(1, lastId);
                List<StoredPhones> page = new ArrayList<>();
                try (ResultSet rows = select.executeQuery()) {
                    while (rows.next()) {
                        page.add(new StoredPhones(rows.getLong("id"), rows.getString("phone"),
                                rows.getString("phone_secondary")));
                    }
                }
                if (page.isEmpty()) {
                    break;
                }
                for (StoredPhones stored : page) {
                    lastId = stored.id();
                    PersonPhoneNumbers.Split split = PersonPhoneNumbers.split(stored.phone());
                    if (split.isEmpty()) {
                        skipped++;
                        continue;
                    }
                    if (split.problem() != null) {
                        problems++;
                        log.warn("Person phone split organization-agnostic id={}: {}", stored.id(), split.problem());
                    }
                    String secondary = split.secondary() != null
                            ? split.secondary()
                            : stored.secondary();
                    if (equals(split.primary(), stored.phone()) && equals(secondary, stored.secondary())) {
                        unchanged++;
                        continue;
                    }
                    update.setString(1, split.primary());
                    update.setString(2, secondary);
                    update.setLong(3, stored.id());
                    if (update.executeUpdate() != 1) {
                        throw new CustomChangeException(
                                "Person phone split encountered a concurrent change in persons id=" + stored.id());
                    }
                    updated++;
                }
            }
        } catch (SQLException | DatabaseException e) {
            throw new CustomChangeException("Person phone split failed", e);
        }
        log.info("Person phone split: updated={}, unchanged={}, skipped={}, needsReview={}",
                updated, unchanged, skipped, problems);
    }

    private static boolean equals(String left, String right) {
        return left == null ? right == null : left.equals(right);
    }

    private record StoredPhones(long id, String phone, String secondary) {
    }

    @Override
    public ValidationErrors validate(Database database) {
        return new ValidationErrors();
    }

    @Override
    public String getConfirmationMessage() {
        return "Completed person phone split and normalization";
    }

    @Override
    public void setUp() {
    }

    @Override
    public void setFileOpener(ResourceAccessor resourceAccessor) {
    }
}
