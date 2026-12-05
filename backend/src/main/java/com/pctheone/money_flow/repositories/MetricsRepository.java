package com.pctheone.money_flow.repositories;

import com.pctheone.money_flow.entities.OwnerEntity;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.util.List;

//---- Read-only volumetry queries. Native SQL so it can read the unmapped owner.created_at column
//---- and cast the Postgres ENUMs (operation_type, currency) to text.
public interface MetricsRepository extends Repository<OwnerEntity, Integer> {

    @Query(value = "SELECT COUNT(*) FROM owner", nativeQuery = true)
    long totalUsers();

    @Query(value = "SELECT COUNT(*) FROM owner WHERE telegram_chat_id IS NOT NULL", nativeQuery = true)
    long usersWithTelegram();

    @Query(value = "SELECT COUNT(*) FROM owner WHERE terms_accepted_at IS NOT NULL", nativeQuery = true)
    long usersAcceptedTerms();

    @Query(value = "SELECT COUNT(*) FROM owner WHERE created_at >= current_date - :days", nativeQuery = true)
    long newUsers(@Param("days") int days);

    @Query(value = "SELECT COUNT(DISTINCT owner_id) FROM transactions WHERE timestamp >= current_date - :days", nativeQuery = true)
    long activeUsers(@Param("days") int days);

    @Query(value = "SELECT COUNT(*) FROM transactions", nativeQuery = true)
    long totalTransactions();

    @Query(value = "SELECT COUNT(*) FROM transactions WHERE timestamp = current_date", nativeQuery = true)
    long transactionsToday();

    @Query(value = "SELECT COUNT(*) FROM transactions WHERE timestamp >= current_date - :days", nativeQuery = true)
    long transactionsLastDays(@Param("days") int days);

    @Query(value = "SELECT COUNT(*) FROM transactions WHERE operation_type::text = :type", nativeQuery = true)
    long transactionsByType(@Param("type") String type);

    @Query(value = "SELECT COUNT(*) FROM account", nativeQuery = true)
    long totalAccounts();

    @Query(value = "SELECT currency::text, COUNT(*) FROM account GROUP BY currency ORDER BY currency", nativeQuery = true)
    List<Object[]> accountsByCurrency();

    //---- date (text) -> count, for the last 30 days. Missing days just don't appear (filled in Java).
    @Query(value = "SELECT timestamp::text, COUNT(*) FROM transactions WHERE timestamp >= current_date - 29 GROUP BY timestamp", nativeQuery = true)
    List<Object[]> transactionsPerDay();

    @Query(value = "SELECT created_at::date::text, COUNT(*) FROM owner WHERE created_at >= current_date - 29 GROUP BY created_at::date", nativeQuery = true)
    List<Object[]> signupsPerDay();

    //---- Activation funnel per signup week (Monday) plus an all-time row (week NULL), newest week first.
    //---- A transaction's moment is created_at; rows from before V14 have none and fall back to their date.
    //---- Columns: week, signed_up, linked, onboarded, first_tx, returned, eligible, median_hours.
    @Query(value = """
            WITH tx AS (
                SELECT owner_id, COALESCE(created_at, timestamp::timestamp) AS at FROM transactions
            ), cohort AS (
                SELECT o.created_at,
                       date_trunc('week', o.created_at)::date AS week,
                       o.telegram_chat_id IS NOT NULL AS linked,
                       o.onboarding_step::text = 'DONE' AS onboarded,
                       (SELECT MIN(tx.at) FROM tx WHERE tx.owner_id = o.owner_id) AS first_tx,
                       EXISTS (SELECT 1 FROM tx WHERE tx.owner_id = o.owner_id
                               AND tx.at >= o.created_at + interval '7 days'
                               AND tx.at < o.created_at + interval '14 days') AS returned,
                       o.created_at <= now() - interval '14 days' AS eligible
                FROM owner o
            )
            SELECT week::text,
                   COUNT(*),
                   COUNT(*) FILTER (WHERE linked),
                   COUNT(*) FILTER (WHERE onboarded),
                   COUNT(*) FILTER (WHERE first_tx IS NOT NULL),
                   COUNT(*) FILTER (WHERE returned AND eligible),
                   COUNT(*) FILTER (WHERE eligible),
                   percentile_cont(0.5) WITHIN GROUP (
                       ORDER BY GREATEST(EXTRACT(EPOCH FROM first_tx - created_at), 0) / 3600.0
                   ) FILTER (WHERE first_tx IS NOT NULL)
            FROM cohort
            GROUP BY GROUPING SETS ((week), ())
            ORDER BY week DESC NULLS FIRST
            """, nativeQuery = true)
    List<Object[]> activationFunnel();
}
