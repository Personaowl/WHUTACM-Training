package db.migration;

import com.whut.training.config.MySqlInitializer;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

/** Only for empty schemas. Existing installations are checked before being baselined. */
public class V1__Training_schema extends BaseJavaMigration {
    @Override
    public void migrate(Context context) {
        var source = new SingleConnectionDataSource(context.getConnection(), true);
        new MySqlInitializer(new JdbcTemplate(source)).init();
    }
}
