package com.datagate.store;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.Instant;

@Repository
public class BudgetRepository {

    private final JdbcTemplate jdbc;

    public BudgetRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void ensureAccount(String accountKey, long defaultBalance) {
        jdbc.update("""
                        INSERT INTO budget_account (account_key, balance, reserved, version)
                        SELECT ?, ?, 0, 0
                        WHERE NOT EXISTS (SELECT 1 FROM budget_account WHERE account_key = ?)
                        """,
                accountKey, defaultBalance, accountKey);
    }

    public void resetAccount(String accountKey, long balance) {
        jdbc.update("""
                        MERGE INTO budget_account (account_key, balance, reserved, version)
                        KEY (account_key) VALUES (?, ?, 0, 0)
                        """,
                accountKey, balance);
    }

    public boolean reserve(String accountKey, long amount) {
        int updated = jdbc.update("""
                        UPDATE budget_account SET reserved = reserved + ?, version = version + 1
                        WHERE account_key = ? AND balance - reserved >= ?
                        """,
                amount, accountKey, amount);
        return updated == 1;
    }

    public boolean settle(String accountKey, long reservedAmount, long actualAmount, String taskId, Instant now) {
        int updated = jdbc.update("""
                        UPDATE budget_account SET reserved = reserved - ?, balance = balance - ?, version = version + 1
                        WHERE account_key = ? AND reserved >= ?
                        """,
                reservedAmount, actualAmount, accountKey, reservedAmount);
        if (updated != 1) {
            return false;
        }
        ledger(taskId, accountKey, "SETTLE", actualAmount, now);
        return true;
    }

    public boolean refund(String accountKey, long reservedAmount, String taskId, Instant now) {
        int updated = jdbc.update("""
                        UPDATE budget_account SET reserved = reserved - ?, version = version + 1
                        WHERE account_key = ? AND reserved >= ?
                        """,
                reservedAmount, accountKey, reservedAmount);
        if (updated != 1) {
            return false;
        }
        ledger(taskId, accountKey, "REFUND", reservedAmount, now);
        return true;
    }

    public boolean charge(String accountKey, long amount, String taskId, Instant now) {
        int updated = jdbc.update("""
                        UPDATE budget_account SET balance = balance - ?, version = version + 1
                        WHERE account_key = ? AND balance - reserved >= ?
                        """,
                amount, accountKey, amount);
        if (updated != 1) {
            return false;
        }
        ledger(taskId, accountKey, "CHARGE", amount, now);
        return true;
    }

    public long balance(String accountKey) {
        Long value = jdbc.queryForObject(
                "SELECT balance - reserved FROM budget_account WHERE account_key = ?",
                Long.class, accountKey);
        return value == null ? 0 : value;
    }

    private void ledger(String taskId, String accountKey, String type, long amount, Instant now) {
        Long balance = jdbc.queryForObject(
                "SELECT balance FROM budget_account WHERE account_key = ?", Long.class, accountKey);
        jdbc.update("""
                        INSERT INTO budget_entry (task_id, account_key, entry_type, amount, balance_after, created_at)
                        VALUES (?, ?, ?, ?, ?, ?)
                        """,
                taskId, accountKey, type, amount, balance == null ? 0 : balance,
                java.sql.Timestamp.from(now));
    }
}
