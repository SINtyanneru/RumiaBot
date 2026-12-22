package su.rumishistem.rumisanbot.base_system.Software.RumiaBot;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.http.*;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.regex.*;

import su.rumishistem.rumisanbot.base_system.Command;
import su.rumishistem.rumisanbot.base_system.Type.NotePublicSetting;

public class Ishitegawa {
	//川の防災情報（river.go.jp）の観測所コード。旧・水文水質DBの1368080150020とは別
	private static final String DAM_ID = "2256900700001";
	private static final String BASE_URL = "https://www.river.go.jp/kawabou/file/files/tmlist/dam";
	private static final int[] UPDATE_MIN = { 0, 30 };

	private static HttpClient ajax = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
	private static ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();

	private static boolean 取得済み = false;
	private static LocalDateTime 時刻 = LocalDateTime.of(-659, 2, 11, 0, 0);
	private static double 貯水位 = -1;
	private static int 貯水量 = -1;
	private static double 流入量 = -1;
	private static double 放流量 = -1;
	private static double 貯水率 = -1;

	public static void init() {
		next_schedule();
	}

	public  static String dam_format() {
		if (取得済み == false) {
			return "取得中です、お待ちください。\n";
		}

		StringBuilder sb = new StringBuilder();
		sb.append(時刻.format(DateTimeFormatter.ofPattern("yyyy年MM月dd日 a hh時mm分")));
		sb.append(" 現在の石手川ダムの状況です。\n");

		sb.append("貯水率: " + 貯水率 + "%");
		sb.append(" (" + 貯水量 + "x10³m³)\n");

		sb.append("流入量: " + 流入量 + "m³/s\n");
		sb.append("放流量: " + 放流量 + "m³/s\n");

		sb.append("貯水位: " + 貯水位 + "m\n");

		sb.append("\n");
		sb.append("#石手川ダム\n");
		return sb.toString();
	}

	private static void next_schedule() {
		long delay = calc_delay();

		scheduler.schedule(new Runnable() {
			@Override
			public void run() {
				try {
					update();
				} catch (InterruptedException ex) {
					return;
				} catch (Exception ex) {
					StringBuilder sb = new StringBuilder();
					sb.append("#石手川ダム 貯水率の取得に失敗しました。\n");
					sb.append("```\n");
					sb.append(ex.getMessage() + "\n");
					sb.append("```");
					note(sb.toString());
					return;
				} finally {
					next_schedule();
				}
			}
		}, delay, TimeUnit.MILLISECONDS);
	}

	//次の実行までのミリ秒。秒単位で切り捨てると最大1秒早く実行され、
	//取得失敗時に同じ枠（毎時0分/30分の10秒）を繰り返して失敗ノートを連投してしまう
	private static long calc_delay() {
		LocalDateTime now = LocalDateTime.now();
		int min = now.getMinute();
		int sec = now.getSecond();

		for (int m:UPDATE_MIN) {
			if (min < m || (min == m && sec < 10)) {
				LocalDateTime target = now.withMinute(m).withSecond(10).withNano(0);
				return ChronoUnit.MILLIS.between(now, target) + 1;
			}
		}

		LocalDateTime target = now.plusHours(1).withMinute(0).withSecond(10).withNano(0);
		return ChronoUnit.MILLIS.between(now, target) + 1;
	}

	private static void note(String text) {
		Command.misskey_create_note(text, null, null, NotePublicSetting.Public, false);
	}

	private static void update() throws InterruptedException {
		//ファイルは10分刻みで、直近の枠はまだ公開されていないことがあるので遡って探す
		LocalDateTime now = LocalDateTime.now();
		LocalDateTime slot = now.withMinute(now.getMinute() / 10 * 10).withSecond(0).withNano(0);
		for (int i = 0; i < 4; i++) {
			LocalDateTime target = slot.minusMinutes(i * 10);
			String url = BASE_URL + "/" + target.format(DateTimeFormatter.ofPattern("yyyyMMdd/HHmm")) + "/" + DAM_ID + ".json";
			Optional<String> data = get_data(url);
			if (data.isPresent() && apply(data.get())) {
				System.out.println("[石手川] 更新しました。");
				System.out.println("[石手川]     時刻" + 時刻.toString());
				System.out.println("[石手川]     貯水位" + 貯水位 + "m");
				System.out.println("[石手川]     貯水量" + 貯水量 + "x10^3m^3 ("+貯水率+"%)");
				System.out.println("[石手川]     流入量" + 流入量 + "m^3/s");
				System.out.println("[石手川]     放流量" + 放流量 + "m^3/s");
				note(dam_format());
				return;
			}
			//マナー
			Thread.sleep(1000);
		}

		System.err.println("[石手川] 取得できませんでした。");
		StringBuilder sb = new StringBuilder();
		sb.append("#石手川ダム 貯水率の取得に失敗しました。\n");
		note(sb.toString());
	}

	//JSONのobsValue（最新値）を取り出す。項目ごとの品質コード(Ccd)が0でない値は欠測扱い
	private static boolean apply(String json) {
		int start = json.indexOf("\"obsValue\"");
		int end = json.indexOf("\"min10Values\"");
		if (start < 0 || end < 0 || end < start) return false;
		String obs = json.substring(start, end);

		String time = get_string(obs, "obsTime");
		Double level = get_number(obs, "storLvl");
		Double volume = get_number(obs, "storCap");
		Double rate = get_number(obs, "storPcntIrr");
		Double inflow = get_number(obs, "allSink");
		Double outflow = get_number(obs, "allDisch");
		if (time == null || level == null || volume == null || rate == null || inflow == null || outflow == null) {
			return false;
		}

		時刻 = LocalDateTime.parse(time, DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm"));
		貯水位 = level;
		貯水量 = volume.intValue();
		貯水率 = rate;
		流入量 = inflow;
		放流量 = outflow;
		取得済み = true;
		return true;
	}

	private static String get_string(String json, String name) {
		Matcher rgx = Pattern.compile("\"" + name + "\":\"([^\"]*)\"").matcher(json);
		if (rgx.find() == false) return null;
		return rgx.group(1);
	}

	private static Double get_number(String json, String name) {
		Matcher rgx = Pattern.compile("\"" + name + "\":(-?[0-9]+(?:\\.[0-9]+)?)").matcher(json);
		if (rgx.find() == false) return null;
		//品質コードが0以外（欠測等）なら値を使わない
		Matcher ccd = Pattern.compile("\"" + name + "Ccd\":(-?[0-9]+)").matcher(json);
		if (ccd.find() && Integer.parseInt(ccd.group(1)) != 0) return null;
		return Double.parseDouble(rgx.group(1));
	}

	private static Optional<String> get_data(String url) throws InterruptedException {
		HttpRequest.Builder b = HttpRequest.newBuilder();
		try {
			b.uri(new URI(url));
		} catch (URISyntaxException ex) {
			//あるわけねーだろ
		}
		b.timeout(Duration.ofSeconds(10));
		b.header("User-Agent", "RumiaBot");
		b.GET();
		HttpRequest request = b.build();

		HttpResponse<String> response;
		try {
			response = ajax.send(request, BodyHandlers.ofString());
		} catch (IOException ex) {
			return Optional.empty();
		}

		if (response.statusCode() != 200) {
			return Optional.empty();
		}

		return Optional.of(response.body());
	}
}
