package su.rumishistem.rumisanbot.Fluxer;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

import com.j4fluxer.entities.channel.TextChannel;
import com.j4fluxer.entities.guild.Guild;
import com.j4fluxer.entities.message.Message;
import com.j4fluxer.events.message.GuildMessageReceivedEvent;
import com.j4fluxer.events.message.MessageDeleteEvent;
import com.j4fluxer.events.message.MessageReactionAddEvent;
import com.j4fluxer.events.message.MessageReactionRemoveEvent;
import com.j4fluxer.events.message.MessageUpdateEvent;
import com.j4fluxer.events.session.ReadyEvent;
import com.j4fluxer.fluxer.Fluxer;
import com.j4fluxer.fluxer.FluxerBuilder;
import com.j4fluxer.hooks.ListenerAdapter;

import su.rumishistem.rumi_java_logger.SeverityLevel;
import su.rumishistem.rumisanbot.BaseSystem;
import su.rumishistem.rumisanbot.Bot;
import su.rumishistem.rumisanbot.Main;

public class FluxerBot {
	private final Fluxer bot;
	private String self_id;

	//リプライ・リアクションはMessageオブジェクト経由でしかできないため、受信した物を覚えておく
	private final Map<String, Message> message_cache = new LinkedHashMap<String, Message>() {
		@Override
		protected boolean removeEldestEntry(Map.Entry<String, Message> eldest) {
			return size() > 500;
		}
	};

	public FluxerBot(String token) {
		this.bot = FluxerBuilder.create(token).build();

		bot.addEventListener(new ListenerAdapter() {
			@Override
			public void onReady(ReadyEvent e) {
				Main.logger.print(SeverityLevel.Ok, "Fluxerへﾛｸﾞｲﾝしました。");
				Main.logger.print(SeverityLevel.Ok, "FluxerBot: " + e.getUsername() + "("+e.getUserId()+")");
				self_id = e.getUserId();

				Bot.fluxer_ready = true;
			}

			@Override
			public void onGuildMessageReceived(GuildMessageReceivedEvent e) {
				try {
					cache_message(e.getMessage());
					BaseSystem.send_event("FLUXER", "MESSAGE_RECEIVE", new HashMap<String, Object>(){{
						put("GUILD_ID", e.getGuild().getId());
						put("CHANNEL_ID", e.getChannel().getId());

						put("USER_ID", e.getAuthor().getId());
						put("USER_UID", e.getAuthor().getUsername() + "#" + e.getAuthor().getDiscriminator());
						put("USER_NAME", e.getAuthor().getUsername() + "#" + e.getAuthor().getDiscriminator());
						put("USER_ICON", e.getAuthor().getAvatarUrl());

						put("MESSAGE_ID", e.getMessage().getId());
						put("MESSAGE_TEXT", e.getMessage().getContent());
					}});
				} catch (Exception ex) {
					ex.printStackTrace();
				}
			}

			@Override
			public void onMessageUpdate(MessageUpdateEvent e) {
				try {
					if (e.getMessage() != null) cache_message(e.getMessage());
					BaseSystem.send_event("FLUXER", "MESSAGE_UPDATE", new HashMap<String, Object>(){{
						put("GUILD_ID", e.getGuildId());
						put("CHANNEL_ID", e.getChannelId());
						put("MESSAGE_ID", e.getMessageId());
						put("MESSAGE_TEXT", e.getMessage() != null ? e.getMessage().getContent() : "");
					}});
				} catch (Exception ex) {
					ex.printStackTrace();
				}
			}

			@Override
			public void onMessageDelete(MessageDeleteEvent e) {
				try {
					synchronized (message_cache) {
						message_cache.remove(e.getMessageId());
					}
					BaseSystem.send_event("FLUXER", "MESSAGE_DELETE", new HashMap<String, Object>(){{
						put("GUILD_ID", e.getGuildId());
						put("CHANNEL_ID", e.getChannelId());
						put("MESSAGE_ID", e.getMessageId());
					}});
				} catch (Exception ex) {
					ex.printStackTrace();
				}
			}

			@Override
			public void onMessageReactionAdd(MessageReactionAddEvent e) {
				try {
					BaseSystem.send_event("FLUXER", "MESSAGE_REACTION_ADD", new HashMap<String, Object>(){{
						put("GUILD_ID", e.getGuild() != null ? e.getGuild().getId() : "");
						put("CHANNEL_ID", e.getChannel() != null ? e.getChannel().getId() : "");
						put("MESSAGE_ID", e.getMessageId());
						put("USER_ID", e.getUserId());
						put("EMOJI", e.getEmojiName());
					}});
				} catch (Exception ex) {
					ex.printStackTrace();
				}
			}

			@Override
			public void onMessageReactionRemove(MessageReactionRemoveEvent e) {
				try {
					BaseSystem.send_event("FLUXER", "MESSAGE_REACTION_REMOVE", new HashMap<String, Object>(){{
						put("GUILD_ID", e.getGuild() != null ? e.getGuild().getId() : "");
						put("CHANNEL_ID", e.getChannel() != null ? e.getChannel().getId() : "");
						put("MESSAGE_ID", e.getMessageId());
						put("USER_ID", e.getUserId());
						put("EMOJI", e.getEmojiName());
					}});
				} catch (Exception ex) {
					ex.printStackTrace();
				}
			}
		});
	}

	private void cache_message(Message message) {
		synchronized (message_cache) {
			message_cache.put(message.getId(), message);
		}
	}

	private Message get_cached_message(String message_id) {
		synchronized (message_cache) {
			return message_cache.get(message_id);
		}
	}

	private TextChannel get_channel(String guild_id, String channel_id) {
		Guild guild = bot.getGuildById(guild_id);
		if (guild == null) return null;
		return guild.getTextChannelById(channel_id);
	}

	//メッセージ送信。reply_idがあればリプライになる
	public void send_message(String guild_id, String channel_id, String text, String reply_id) {
		if (reply_id != null) {
			Message target = get_cached_message(reply_id);
			if (target != null) {
				target.reply(text).queue(new Consumer<Message>() {
					@Override
					public void accept(Message message) {
						cache_message(message);
					}
				}, new Consumer<Throwable>() {
					@Override
					public void accept(Throwable ex) {
						ex.printStackTrace();
					}
				});
				return;
			}
			//キャッシュに無い物へのリプライは通常送信に落とす
			Main.logger.print(SeverityLevel.Error, "Fluxerリプライ先がキャッシュにありません: " + reply_id);
		}

		TextChannel channel = get_channel(guild_id, channel_id);
		if (channel == null) {
			Main.logger.print(SeverityLevel.Error, "Fluxerチャンネルが見つかりません: " + guild_id + "/" + channel_id);
			return;
		}
		channel.sendMessage(text).queue(new Consumer<Message>() {
			@Override
			public void accept(Message message) {
				cache_message(message);
			}
		}, new Consumer<Throwable>() {
			@Override
			public void accept(Throwable ex) {
				ex.printStackTrace();
			}
		});
	}

	//リアクション。emojiはUnicode絵文字かカスタム絵文字の「名前:ID」
	public void reaction(String guild_id, String channel_id, String message_id, String emoji) {
		Message target = get_cached_message(message_id);
		if (target == null) {
			Main.logger.print(SeverityLevel.Error, "Fluxerリアクション先がキャッシュにありません: " + message_id);
			return;
		}
		target.addReaction(emoji).queue(new Consumer<Void>() {
			@Override
			public void accept(Void v) {
			}
		}, new Consumer<Throwable>() {
			@Override
			public void accept(Throwable ex) {
				ex.printStackTrace();
			}
		});
	}

	public String get_self_id() {
		return self_id;
	}
}
