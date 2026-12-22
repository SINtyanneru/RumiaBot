package su.rumishistem.rumisanbot;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CountDownLatch;

import net.dv8tion.jda.api.OnlineStatus;
import net.dv8tion.jda.api.entities.Activity;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.entities.emoji.CustomEmoji;
import net.dv8tion.jda.api.entities.emoji.Emoji;
import net.dv8tion.jda.api.interactions.commands.SlashCommandInteraction;
import su.rumishistem.rsdf_java.RSDFDecoder;
import su.rumishistem.rsdf_java.RSDFEncoder;
import su.rumishistem.rumi_java_logger.SeverityLevel;
import su.rumishistem.rumisanbot.Misskey.API;

public class BaseSystem {
	private static ArrayBlockingQueue<String> bw_queue = new ArrayBlockingQueue<>(100);
	private static CountDownLatch shutdown_cdl = new CountDownLatch(1);

	//TODO:BaseSystemがエラー落ちしたら自動的に再起動をかけるべき

	public static void boot() throws IOException {
		Main.logger.print(SeverityLevel.Notice, "ﾍﾞｰｽｼｽﾃﾑを起動しています...");

		ProcessBuilder pb = new ProcessBuilder(Main.JVM_PATH, "-jar", "./build/os.jar");

		//SQL設定はBaseSystemへ環境変数で受け渡す（引数だとpsで見えてしまうため）
		if (Config.SQL.host != null) {
			pb.environment().put("RUMIABOT_SQL_HOST", Config.SQL.host);
			pb.environment().put("RUMIABOT_SQL_PORT", Config.SQL.port);
			pb.environment().put("RUMIABOT_SQL_DB", Config.SQL.db);
			pb.environment().put("RUMIABOT_SQL_USER", Config.SQL.user);
			pb.environment().put("RUMIABOT_SQL_PASSWORD", Config.SQL.password);
		}

		Process p = pb.start();

		new Thread(new Runnable() {
			@Override
			public void run() {
				try {
					BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()));
					String line;
					while ((line = br.readLine()) != null) {
						try {
							if (line.startsWith("\\")) {
								receive_event(line.substring(1));
							} else if (line.startsWith("/")) {
								receive_command(line.substring(1).split(" "));
							} else if (line.startsWith(">")) {
								Main.logger.print(SeverityLevel.Debug, "[ BaseSystem ] " + line.substring(1));
							}
						} catch (Exception ex) {
							ex.printStackTrace();
						}
					}
				} catch (IOException ex) {
					ex.printStackTrace();
				}
			}
		}).start();

		new Thread(new Runnable() {
			@Override
			public void run() {
				try {
					BufferedReader br = new BufferedReader(new InputStreamReader(p.getErrorStream()));
					String line;
					while ((line = br.readLine()) != null) {
						Main.logger.print(SeverityLevel.Error, "[ BaseSystem ] " + line);
					}
				} catch (IOException ex) {
					ex.printStackTrace();
				}
			}
		}).start();

		//読む
		new Thread(new Runnable() {
			@Override
			public void run() {
				BufferedWriter bw = new BufferedWriter(new OutputStreamWriter(p.getOutputStream()));
				while (true) {
					try {
						String message = bw_queue.take();
						bw.write(message + "\n");
						bw.flush();
					} catch (Exception ex) {
						ex.printStackTrace();
					}
				}
			}
		}).start();

		//シャットダウン処理
		Runtime.getRuntime().addShutdownHook(new Thread(new Runnable() {
			@Override
			public void run() {
				p.destroy();
				Main.logger.print(SeverityLevel.Ok, "ﾍﾞｰｽｼｽﾃﾑをｼｬｯﾄﾀﾞｳﾝしました");
			}
		}));

		Main.logger.print(SeverityLevel.Ok, "ﾍﾞｰｽｼｽﾃﾑが起動しました、BOTは正常です。");

		send_event("MISSKEY", "SELF_USER", new HashMap<>(){{
			put("ID", Bot.get_misskey().self_user_id);
			put("UID", Bot.get_misskey().self_uid);
			put("HOST", Bot.get_misskey().self_host);
		}});

		send_event("DISCORD", "SELF_USER", new HashMap<>(){{
			put("ID", Bot.get_discord().self_id);
		}});

		send_event("FLUXER", "SELF_USER", new HashMap<>(){{
			put("ID", Bot.get_fluxer().get_self_id());
		}});
	}

	private static void receive_event(String arg) {
		System.out.println("[ BaseSystem ] ｲﾍﾞﾝﾄ:" + arg);
		if (arg.equals("SHUTDOWN")) {
			shutdown_cdl.countDown();
		}
	}

	private static void receive_command(String[] cmd) throws IOException, InterruptedException {
		String cmd_id = cmd[cmd.length - 1].substring(1, cmd[cmd.length - 1].length() -1);
		//System.out.println("[ BaseSystem ] Command:" + cmd_id);

		switch (cmd[0]) {
			case "MISSKEY": {
				if (cmd[1].equals("NOTE")) {
					String note_text = new String(Base64.getDecoder().decode(cmd[2]), StandardCharsets.UTF_8);
					String reply_id = cmd[3];
					String quote_id = cmd[4];
					String public_setting = "public";
					boolean local_only = cmd[6].equals("true");

					switch (cmd[5]) {
						case "PUBLIC":
							public_setting = "public";
							break;
						case "HOME":
							public_setting = "home";
							break;
						case "DM":
							public_setting = "specified";
							break;
					}

					if (reply_id.equals("null")) reply_id = null;
					if (quote_id.equals("null")) quote_id = null;

					API.create_note(note_text, reply_id, quote_id, public_setting, local_only);
					return;
				}

				if (cmd[1].equals("FOLLOW")) {
					String user_id = new String(Base64.getDecoder().decode(cmd[2]), StandardCharsets.UTF_8);
					API.follow(user_id);
					return;
				}

				if (cmd[1].equals("UNFOLLOW")) {
					String user_id = new String(Base64.getDecoder().decode(cmd[2]), StandardCharsets.UTF_8);
					API.unfollow(user_id);
					return;
				}

				if (cmd[1].equals("BLOCK")) {
					String user_id = new String(Base64.getDecoder().decode(cmd[2]), StandardCharsets.UTF_8);
					API.block(user_id);
					return;
				}

				if (cmd[1].equals("UNBLOCK")) {
					String user_id = new String(Base64.getDecoder().decode(cmd[2]), StandardCharsets.UTF_8);
					API.unblock(user_id);
					return;
				}

				if (cmd[1].equals("NOTE_REACTION")) {
					String note_id = new String(Base64.getDecoder().decode(cmd[2]), StandardCharsets.UTF_8);
					String reaction_id = new String(Base64.getDecoder().decode(cmd[3]), StandardCharsets.UTF_8);
					API.create_reaction(note_id, reaction_id);
					return;
				}
				break;
			}

			case "DISCORD": {
				if (cmd[1].equals("STATUS")) {
					Main.logger.print(SeverityLevel.Notice, "ｽﾃｰﾀｽ変更: " + cmd[2]);

					switch (cmd[2]) {
						case "ONLINE":
							Bot.get_discord().get_jda().getPresence().setStatus(OnlineStatus.ONLINE);
							return;
						case "IDLE":
							Bot.get_discord().get_jda().getPresence().setStatus(OnlineStatus.IDLE);
							return;
						case "DO_NOT_DISTURB":
							Bot.get_discord().get_jda().getPresence().setStatus(OnlineStatus.DO_NOT_DISTURB);
							return;
						case "OFFLINE":
							Bot.get_discord().get_jda().getPresence().setStatus(OnlineStatus.OFFLINE);
							return;
					}
				} else if (cmd[1].equals("ACTIVITY")) {
					String text = new String(Base64.getDecoder().decode(cmd[3]), StandardCharsets.UTF_8);
					Main.logger.print(SeverityLevel.Notice, "ｱｸﾃｨﾋﾞﾃｨ変更: " + cmd[2] + "("+text+")");

					switch (cmd[2]) {
						case "PLAYING":
							Bot.get_discord().get_jda().getPresence().setActivity(Activity.playing(text));
							return;
						case "WATCHING":
							Bot.get_discord().get_jda().getPresence().setActivity(Activity.watching(text));
							return;
						case "STREAMING":
							Bot.get_discord().get_jda().getPresence().setActivity(Activity.streaming(text, new String(Base64.getDecoder().decode(cmd[4]), StandardCharsets.UTF_8)));
							return;
					}
				} else if (cmd[1].equals("INTERACTION")) {
					String interaction_id = cmd[3];
					SlashCommandInteraction interaction = Bot.get_discord().get_interaction(interaction_id);

					if (interaction == null) {
						System.out.println("インタラクションがありません: " + interaction_id);
						send_basesystem("<"+cmd_id+"> 0x4000");
						return;
					}

					switch (cmd[2]) {
						case "PUBLIC_DEFER": {
							interaction.deferReply().setEphemeral(false).queue();
							return;
						}

						case "PRIVATE_DEFER": {
							interaction.deferReply().setEphemeral(true).queue();
							return;
						}

						case "REPLY": {
							Map<String, Object> data = RSDFDecoder.decode(Base64.getDecoder().decode(cmd[5])).get_dict();
							String text = null;
							if (data.get("TEXT") != null) text = (String)data.get("TEXT");

							switch (cmd[4]) {
								case "DEFER_REPLY": {
									interaction.getHook().editOriginal(text).queue();
									//最終応答が済んだのでインタラクションを掃除する
									Bot.get_discord().remove_interaction(interaction_id);
									return;
								}

								case "REPLY": {
									boolean ephemeral = (boolean)data.get("PRIVATE");
									interaction.reply(text).setEphemeral(ephemeral).queue();
									//最終応答が済んだのでインタラクションを掃除する
									Bot.get_discord().remove_interaction(interaction_id);
									return;
								}
							}
						}
					}
				} else if (cmd[1].equals("MESSAGE")) {
					switch (cmd[2]) {
						//メッセージ送信
						case "SEND": {
							String channel_id = cmd[3];
							String text = new String(Base64.getDecoder().decode(cmd[4]), StandardCharsets.UTF_8);
							String reply_id = null;

							if (cmd[5].equals("null") == false) reply_id = cmd[5];

							//チャンネルを取得
							TextChannel channel = Bot.get_discord().get_jda().getTextChannelById(channel_id);
							if (channel == null) return;

							if (reply_id == null) {
								channel.sendMessage(text).queue();
							} else {
								channel.sendMessage(text).setMessageReference(reply_id).queue();
							}
							return;
						}


						//リアクション
						case "REACTION": {
							String channel_id = cmd[3];
							String message_id = cmd[4];
							String emoji_name = cmd[5];
							String emoji_id = cmd[6];

							//チャンネルを取得
							TextChannel channel = Bot.get_discord().get_jda().getTextChannelById(channel_id);
							if (channel == null) return;
							channel.retrieveMessageById(message_id).queue(msg->{
								CustomEmoji emoji = Emoji.fromCustom(emoji_name, Long.parseLong(emoji_id), false);
								msg.addReaction(emoji).queue();
							});

							return;
						}
					}
				}
				break;
			}

			case "FLUXER": {
				if (cmd[1].equals("MESSAGE")) {
					switch (cmd[2]) {
						//メッセージ送信（リプライ含む）
						case "SEND": {
							String guild_id = cmd[3];
							String channel_id = cmd[4];
							String text = new String(Base64.getDecoder().decode(cmd[5]), StandardCharsets.UTF_8);
							String reply_id = null;
							if (cmd[6].equals("null") == false) reply_id = cmd[6];
							Bot.get_fluxer().send_message(guild_id, channel_id, text, reply_id);
							return;
						}

						//リアクション
						case "REACTION": {
							String guild_id = cmd[3];
							String channel_id = cmd[4];
							String message_id = cmd[5];
							String emoji = new String(Base64.getDecoder().decode(cmd[6]), StandardCharsets.UTF_8);
							Bot.get_fluxer().reaction(guild_id, channel_id, message_id, emoji);
							return;
						}
					}
				}
				break;
			}

			default:
				send_basesystem("<"+cmd_id+"> 0x4000");
				break;
		}
	}

	public static void send_basesystem(String message) {
		bw_queue.offer(message);
	}

	public static void send_event(String genre, String name, Map<String, Object> data) {
		try {
			send_basesystem("@"+genre+" "+name+" "+Base64.getEncoder().encodeToString(RSDFEncoder.encode(data)));
		} catch (IOException ex) {
		}
	}
}
