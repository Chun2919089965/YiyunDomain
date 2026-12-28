package cn.chlchun.yiyundomain.storage;

import cn.chlchun.yiyundomain.core.economy.Payment;
import cn.chlchun.yiyundomain.core.service.Commit;
import cn.chlchun.yiyundomain.core.service.DomainStore.PaymentState;
import cn.chlchun.yiyundomain.core.service.DomainStore.StoreException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

final class PaymentLedger {
    private static final String INSERT = "INSERT INTO yiyundomain_payment (operation_id, line_no, domain_id, kind, payer_id, "
            + "payee_id, amount_minor, fee_minor, status, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
    private static final String UPDATE = "status = ?, updated_at = ? WHERE operation_id = ? AND line_no = ?";
    private final Database database;
    private final Dialect dialect;

    PaymentLedger(Database database) {
        this.database = database;
        this.dialect = database.dialect();
    }

    void reserve(List<Commit> commits) throws StoreException {
        if (commits.stream().noneMatch(commit -> commit.payments().stream().anyMatch(payment -> payment.from() != null))) {
            return;
        }
        database.transaction("登记扣款意图", connection -> {
            try (var statement = connection.prepareStatement(INSERT)) {
                for (Commit commit : commits) {
                    for (int line = 0; line < commit.payments().size(); line++) {
                        if (commit.payments().get(line).from() != null) {
                            bind(statement, commit, line, PaymentState.WITHDRAWING);
                            statement.addBatch();
                        }
                    }
                }
                statement.executeBatch();
            }
            return null;
        });
    }

    private void bind(PreparedStatement statement, Commit commit, int line, PaymentState state) throws SQLException {
        Payment payment = commit.payments().get(line);
        dialect.setUuid(statement, 1, commit.history().operationId());
        statement.setInt(2, line);
        dialect.setUuid(statement, 3, commit.history().domain().value());
        statement.setString(4, payment.kind());
        dialect.setUuid(statement, 5, payment.from());
        dialect.setUuid(statement, 6, payment.to());
        statement.setLong(7, payment.amount().minorUnits());
        statement.setLong(8, payment.fee().minorUnits());
        statement.setString(9, state.name());
        statement.setLong(10, commit.history().at().toEpochMilli());
        statement.setLong(11, System.currentTimeMillis());
    }

    void commit(Connection connection, Commit commit, JdbcDomainStore.@Nullable GroupStatements group) throws SQLException {
        for (int line = 0; line < commit.payments().size(); line++) {
            Payment payment = commit.payments().get(line);
            PaymentState state = payment.to() == null ? PaymentState.SETTLED : PaymentState.COMMITTED;
            boolean advanced = payment.optional() && payment.from() == null;
            if ((payment.from() != null || advanced) && update(connection, commit.history().operationId(), line, state,
                    " AND status = 'WITHDRAWING'", advanced, group) == 1) {
                continue;
            }
            try (var statement = connection.prepareStatement(INSERT)) {
                bind(statement, commit, line, state);
                statement.executeUpdate();
            }
        }
    }

    void state(UUID operation, int line, PaymentState state) throws StoreException {
        database.transaction("更新结算状态", connection -> {
            String condition = switch (state) {
                case SETTLED -> " AND status = 'COMMITTED'";
                case REFUNDED -> " AND status = 'REFUND_PENDING'";
                case FAILED, REFUND_PENDING -> " AND status = 'WITHDRAWING'";
                case UNCERTAIN -> " AND status IN ('WITHDRAWING', 'COMMITTED', 'REFUND_PENDING')";
                default -> throw new SQLException("不允许的资金状态: " + state);
            };
            if (update(connection, operation, line, state, condition, false, null) != 1) {
                throw new SQLException("资金状态已变更: " + operation + "/" + line);
            }
            return null;
        });
    }

    private int update(Connection connection, UUID operation, int line, PaymentState state, String condition,
                       boolean advanced, JdbcDomainStore.@Nullable GroupStatements group) throws SQLException {
        String sql = "UPDATE yiyundomain_payment SET " + (advanced ? "payer_id = NULL, " : "") + UPDATE;
        try (var own = group == null ? connection.prepareStatement(sql + condition) : null) {
            var statement = group == null ? own : group.get(sql + condition);
            statement.setString(1, state.name());
            statement.setLong(2, System.currentTimeMillis());
            dialect.setUuid(statement, 3, operation);
            statement.setInt(4, line);
            return statement.executeUpdate();
        }
    }
}
