package db.migration;

import java.sql.Connection;
import java.sql.SQLException;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

public class V21__UserSavedFounder extends BaseJavaMigration {
    @Override
    public void migrate(Context context) throws Exception {
        Connection connection = context.getConnection();
        execute(connection, """
                CREATE TABLE user_saved_founder (
                    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
                    user_id UUID NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
                    founder_id UUID NOT NULL REFERENCES founder(id) ON DELETE CASCADE,
                    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
                    CONSTRAINT uq_user_saved_founder_user_founder UNIQUE (user_id, founder_id)
                )
                """);
        execute(connection, """
                CREATE INDEX idx_user_saved_founder_user_created
                    ON user_saved_founder(user_id, created_at DESC)
                """);
    }

    private static void execute(Connection connection, String sql) throws SQLException {
        try (var statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }
}
