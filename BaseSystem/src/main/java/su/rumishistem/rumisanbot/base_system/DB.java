package su.rumishistem.rumisanbot.base_system;

import su.rumishistem.rumi_java_sql.SQL;
import su.rumishistem.rumi_java_sql.SQLC;

//SQL接続。設定はBotがConfig.iniから読み、環境変数で受け渡される
public class DB {
	private static boolean enabled = false;

	public static void init() {
		String host = System.getenv("RUMIABOT_SQL_HOST");
		if (host == null) {
			System.out.println("SQL設定が無いため、SQLには接続しません");
			return;
		}

		String port = System.getenv("RUMIABOT_SQL_PORT");
		if (port == null) port = "3306";
		String db = System.getenv("RUMIABOT_SQL_DB");
		String user = System.getenv("RUMIABOT_SQL_USER");
		String password = System.getenv("RUMIABOT_SQL_PASSWORD");

		//fat jar化でMETA-INF/services/java.sql.DriverがSQLite側に上書きされるため、明示的に登録する
		try {
			Class.forName("org.mariadb.jdbc.Driver");
		} catch (Exception ex) {
			System.out.println("MariaDBドライバーを読み込めませんでした: " + ex.getMessage());
			return;
		}

		SQL.connect(host, port, db, user, password);

		//接続確認
		try (SQLC sqlc = SQL.new_auto_commit_connection()) {
			sqlc.select_execute("SELECT 1", new Object[0]);
			enabled = true;
			System.out.println("SQLへ接続しました: " + host + ":" + port + "/" + db);
		} catch (Exception ex) {
			System.out.println("SQLへ接続できませんでした: " + ex.getMessage());
		}
	}

	public static boolean is_enabled() {
		return enabled;
	}

	//都度接続を作る（プールはしない）
	public static SQLC new_connection() throws Exception {
		return SQL.new_connection();
	}

	public static SQLC new_auto_commit_connection() throws Exception {
		return SQL.new_auto_commit_connection();
	}
}
