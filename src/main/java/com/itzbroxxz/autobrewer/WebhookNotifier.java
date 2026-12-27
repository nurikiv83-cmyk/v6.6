package com.itzbroxxz.autobrewer;

import com.google.gson.JsonObject;
import net.minecraft.client.MinecraftClient;
import net.minecraft.text.Text;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * Reliable async notifier for Discord Webhooks and Telegram Bot alerts.
 * Uses HTTP/1.1 + POST JSON (avoids Java 21 HTTP/2 stalls & URL-encoding bugs)
 * and reports exact HTTP status codes on Test Alert.
 */
public class WebhookNotifier {
	private final HttpClient http = HttpClient.newBuilder()
			.version(HttpClient.Version.HTTP_1_1)
			.connectTimeout(Duration.ofSeconds(10))
			.build();

	public void sendAlert(AutoBrewerConfig cfg, String title, String details) {
		if (cfg == null) return;
		String discordMsg = "**[BaseCore AI]** " + title + "\n" + details;
		String tgMsg = "[BaseCore AI] " + title + "\n" + details;

		if (cfg.discordWebhookUrl != null && !cfg.discordWebhookUrl.isBlank()) {
			sendDiscordAsync(null, cfg.discordWebhookUrl.trim(), discordMsg);
		}
		if (hasTelegram(cfg)) {
			sendTelegramAsync(null, cfg.telegramBotToken.trim(), cfg.telegramChatId.trim(), tgMsg);
		}
	}

	public void sendTestAlert(MinecraftClient client, AutoBrewerConfig cfg) {
		if (cfg == null) return;
		if (!isConfigured(cfg)) {
			notifyChat(client, "§e[BaseCore AI] Add a Telegram Bot Token + Chat ID (or Discord URL) first.");
			return;
		}
		if (cfg.discordWebhookUrl != null && !cfg.discordWebhookUrl.isBlank()) {
			sendDiscordAsync(client, cfg.discordWebhookUrl.trim(),
					"**[BaseCore AI]** Test Alert\nBaseCore AI v6.4 notifications are active!");
		}
		if (hasTelegram(cfg)) {
			sendTelegramAsync(client, cfg.telegramBotToken.trim(), cfg.telegramChatId.trim(),
					"[BaseCore AI] Test Alert\nBaseCore AI v6.4 notifications are active!");
		}
	}

	private void sendDiscordAsync(MinecraftClient client, String url, String content) {
		try {
			JsonObject payload = new JsonObject();
			payload.addProperty("content", content);
			HttpRequest req = HttpRequest.newBuilder()
					.uri(URI.create(url))
					.timeout(Duration.ofSeconds(12))
					.header("Content-Type", "application/json")
					.POST(HttpRequest.BodyPublishers.ofString(payload.toString(), StandardCharsets.UTF_8))
					.build();
			http.sendAsync(req, HttpResponse.BodyHandlers.ofString())
					.thenAccept(res -> {
						if (client != null) {
							if (res.statusCode() >= 200 && res.statusCode() < 300) {
								notifyChat(client, "§a[BaseCore AI] Discord alert sent! (HTTP " + res.statusCode() + ")");
							} else {
								notifyChat(client, "§c[BaseCore AI] Discord failed: HTTP " + res.statusCode());
							}
						}
					})
					.exceptionally(err -> {
						if (client != null) {
							notifyChat(client, "§c[BaseCore AI] Discord network error: " + shortError(err));
						}
						return null;
					});
		} catch (Exception e) {
			if (client != null) {
				notifyChat(client, "§c[BaseCore AI] Invalid Discord URL: " + shortError(e));
			}
		}
	}

	private void sendTelegramAsync(MinecraftClient client, String token, String chatId, String text) {
		try {
			JsonObject payload = new JsonObject();
			payload.addProperty("chat_id", chatId);
			payload.addProperty("text", text);

			String url = "https://api.telegram.org/bot" + token + "/sendMessage";
			HttpRequest req = HttpRequest.newBuilder()
					.uri(URI.create(url))
					.timeout(Duration.ofSeconds(12))
					.header("Content-Type", "application/json")
					.POST(HttpRequest.BodyPublishers.ofString(payload.toString(), StandardCharsets.UTF_8))
					.build();
			http.sendAsync(req, HttpResponse.BodyHandlers.ofString())
					.thenAccept(res -> {
						if (client != null) {
							if (res.statusCode() == 200) {
								notifyChat(client, "§a[BaseCore AI] Telegram alert sent! (HTTP 200)");
							} else {
								String body = res.body() == null ? "" : res.body().replace("\n", " ");
								if (body.length() > 90) body = body.substring(0, 89) + "…";
								notifyChat(client, "§c[BaseCore AI] Telegram HTTP " + res.statusCode() + ": " + body);
							}
						}
					})
					.exceptionally(err -> {
						if (client != null) {
							notifyChat(client, "§c[BaseCore AI] Telegram error: " + shortError(err));
						}
						return null;
					});
		} catch (Exception e) {
			if (client != null) {
				notifyChat(client, "§c[BaseCore AI] Invalid Telegram config: " + shortError(e));
			}
		}
	}

	private void notifyChat(MinecraftClient client, String msg) {
		if (client == null) return;
		client.execute(() -> {
			if (client.player != null) {
				client.player.sendMessage(Text.literal(msg), false);
			}
		});
	}

	private String shortError(Throwable err) {
		if (err == null) return "Unknown";
		Throwable cause = err.getCause() != null ? err.getCause() : err;
		String msg = cause.getMessage();
		if (msg == null || msg.isBlank()) msg = cause.getClass().getSimpleName();
		return msg.length() > 80 ? msg.substring(0, 79) + "…" : msg;
	}

	private boolean hasTelegram(AutoBrewerConfig cfg) {
		return cfg.telegramBotToken != null && !cfg.telegramBotToken.isBlank()
				&& cfg.telegramChatId != null && !cfg.telegramChatId.isBlank();
	}

	public boolean isConfigured(AutoBrewerConfig cfg) {
		if (cfg == null) return false;
		boolean hasDiscord = cfg.discordWebhookUrl != null && !cfg.discordWebhookUrl.isBlank();
		return hasDiscord || hasTelegram(cfg);
	}
}
